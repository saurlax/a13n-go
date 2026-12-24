"""Save a Live Mobile session as a visible projectless Harness UI conversation."""

import asyncio
import json
import logging
import re
from datetime import UTC, datetime

from a13n_harness import __version__ as harness_version
from a13n_harness.state import HarnessState
from a13n_harness_ui.chat_titles import TitleMessage
from a13n_harness_ui.composition.models import (
    ResolvedAgentNode, ResolvedEnvironmentProfile, ResolvedModelRecipe, ResolvedRunComposition,
)
from a13n_harness_ui.configuration.models import canonical_digest
from a13n_harness_ui.conversation import ConversationExcerpt, checkpoint_excerpt, excerpt_text
from a13n_harness_ui.display_history import import_display_history
from a13n_harness_ui.environment_profiles import FULL_CONTROL_PROFILE
from a13n_harness_ui.errors import HarnessUiError, StoreConflictError, StoreIntegrityError
from a13n_harness_ui.storage.checkpoint_lock import checkpoint_lock
from a13n_harness_ui.storage.continuations import publish_continuation, remove_continuation
from a13n_harness_ui.storage.contracts import Continuation
from a13n_harness_ui.storage.display import DisplayArchive
from a13n_harness_ui.storage.objects import ObjectKind
from a13n_harness_ui.storage.read_models import project_continuation
from a13n_harness_ui.surfaces import ToolImageView
from a13n_harness_ui.thread_files import AttachmentUpload
from pydantic_ai import BinaryContent
from pydantic_ai.messages import (
    ModelRequest, ModelResponse, SpeechPart, TextPart, ToolCallPart, ToolReturnPart, UserPromptPart,
)


def tool_args(part):
    try:
        args = part.args_as_dict()
    except (TypeError, ValueError):
        return {}
    steps = args.get("steps")
    if not isinstance(steps, list):
        return {}
    allowed = {"action", "app", "package", "key", "kind", "node", "direction", "x", "y", "end_x", "end_y"}
    actions = []
    for step in steps:
        if not isinstance(step, dict):
            continue
        action = {key: value for key, value in step.items() if key in allowed and isinstance(value, (str, int))}
        if isinstance(step.get("text"), str):
            action["text_length"] = len(step["text"])
        actions.append(action)
    result = {"steps": actions}
    if isinstance(args.get("tap_interval_ms"), int):
        result["tap_interval_ms"] = args["tap_interval_ms"]
    return result


def tool_result(content):
    if isinstance(content, str):
        try:
            content = json.loads(content)
        except ValueError:
            return {}
    if isinstance(content, list):
        content = next((value for value in content if isinstance(value, dict)), None)
    if not isinstance(content, dict):
        return {}
    keys = {"accepted", "accepted_count", "stopped_at", "error", "screenshot_error", "snapshot_error", "elapsed_ms", "tap_span_ms", "package"}
    return {key: value for key, value in content.items() if key in keys and isinstance(value, (str, int, bool))}


def tool_summary(part):
    # CodeAct programs and stored values can contain arbitrary screen or input text.
    content = tool_result(part.content) if part.tool_name.startswith("mobile_") else {}
    if part.outcome == "retried" and not content:
        content = {"error": "Tool input validation failed"}
    outcome = part.outcome
    if outcome == "success" and (content.get("accepted") is False or any(
        key in content for key in ("error", "stopped_at", "snapshot_error", "screenshot_error")
    )):
        outcome = "failed"
    return content, outcome


def conversation_messages(messages, screenshots):
    """Keep speech as text and mobile tool summaries in normal chat format."""
    history = []
    returned = {
        part.tool_call_id for message in messages for part in message.parts if isinstance(part, ToolReturnPart)
    }
    for message in messages:
        parts = []
        for part in message.parts:
            if isinstance(part, SpeechPart) and part.transcript:
                if part.speaker == "user":
                    parts.append(UserPromptPart(part.transcript, timestamp=message.timestamp or datetime(1970, 1, 1, tzinfo=UTC)))
                else:
                    parts.append(TextPart(part.transcript))
            elif isinstance(part, UserPromptPart):
                text = part.content if isinstance(part.content, str) else "\n".join(
                    item for item in part.content if isinstance(item, str)
                )
                if text.strip():
                    parts.append(UserPromptPart(text, timestamp=part.timestamp))
            elif isinstance(part, TextPart) and part.content:
                parts.append(TextPart(part.content))
            elif isinstance(part, ToolCallPart):
                # Realtime can echo the raw arguments as assistant text beside the call.
                if parts and isinstance(parts[-1], TextPart) and isinstance(part.args, str):
                    if parts[-1].content.strip() == part.args.strip():
                        parts.pop()
                args = tool_args(part) if part.tool_name == "mobile_batch" else {}
                parts.append(ToolCallPart(part.tool_name, args, tool_call_id=part.tool_call_id))
            elif isinstance(part, ToolReturnPart):
                content, outcome = tool_summary(part)
                metadata = screenshots.get(part.tool_call_id)
                parts.append(ToolReturnPart(
                    part.tool_name, content, tool_call_id=part.tool_call_id, timestamp=part.timestamp, metadata=metadata,
                    outcome=outcome,
                ))
        if not parts:
            continue
        if isinstance(message, ModelRequest):
            history.append(ModelRequest(parts, timestamp=message.timestamp))
        elif isinstance(message, ModelResponse):
            metadata = {"a13n.harness-ui.completed": True} if message.state == "complete" and any(
                isinstance(part, TextPart) for part in parts
            ) else None
            history.append(ModelResponse(parts, timestamp=message.timestamp, metadata=metadata))
            interrupted = [
                ToolReturnPart(
                    part.tool_name,
                    {"error": "Live ended before a tool result was recorded. Outcome unknown."},
                    tool_call_id=part.tool_call_id,
                    timestamp=message.timestamp, outcome="interrupted",
                )
                for part in parts if isinstance(part, ToolCallPart) and part.tool_call_id not in returned
            ]
            if interrupted:
                history.append(ModelRequest(interrupted, timestamp=message.timestamp))
    return history


class MobileHistory:
    def __init__(self, ctx, source, resource, settings, guidance):
        self.ctx = ctx
        # HUI 1.1.0 owns checkpoint publication and conflict detection.
        self.store = ctx.host._store
        self.source = source
        self.resource = resource
        self.settings = settings
        self.guidance = guidance
        self.thread_id = None
        self.pending_title_version = None
        self.composition = None
        self.head = None
        self.messages = []
        self.screenshots = {}
        self.detached = False

    async def _ensure_thread(self):
        if self.thread_id is None:
            thread = await self.ctx.create_thread(title="Live Mobile", hidden=False)
            self.thread_id = thread.thread_id
            if self.source.document.auto_chat_title:
                self.pending_title_version = thread.metadata_version

    async def _set_initial_title(self, text, version):
        model_id = self.source.document.chat_title_model
        try:
            if model_id:
                title = await self.ctx.host._generate_chat_title(
                    self.thread_id, [TitleMessage("user", text)], self.source, model_id,
                )
            else:
                sentence = re.split(
                    r"(?<=[。！？])|(?<=[.!?])\s+|(?<=[\u3400-\u9fff][!?])(?=[\u3400-\u9fff])",
                    text, maxsplit=1,
                )[0]
                title = excerpt_text(sentence, 64)
                if not title:
                    return
            await self.ctx.update_thread(self.thread_id, expected_metadata_version=version, title=title)
        except HarnessUiError as exc:
            if exc.code not in {"thread_metadata_conflict", "thread_missing"}:
                logging.getLogger(__name__).info("Live Mobile title unavailable: %s", exc.code)

    async def capture_screenshot(self, part, supplemental=None):
        if self.detached or not isinstance(part, ToolReturnPart) or part.tool_name not in (
            "mobile_batch", "mobile_screenshot", "run_code",
        ) or part.tool_call_id in self.screenshots:
            return
        media = next((
            value for source in (supplemental, part.content) if isinstance(source, (list, tuple))
            for value in reversed(source) if isinstance(value, BinaryContent) and value.media_type == "image/jpeg"
        ), None)
        if media is None:
            return
        await self._ensure_thread()
        try:
            attachment = await self.ctx.host.stage_thread_attachment(
                thread_id=self.thread_id, upload=AttachmentUpload(
                    name=f"live-mobile-{len(self.screenshots) + 1}.jpg",
                    data=media.data,
                    media_type=media.media_type,
                ),
            )
            await self.ctx.host._thread_files.retain(self.thread_id, attachment.attachment_id)
        except (OSError, ValueError):
            self.screenshots[part.tool_call_id] = {"a13n.harness-ui.tool_image_unavailable": True}
        else:
            image = ToolImageView(thread_id=self.thread_id, attachment=attachment)
            self.screenshots[part.tool_call_id] = {"a13n.harness-ui.tool_images": [image.model_dump(mode="json")]}

    async def save(self, stream):
        # A client disconnect must not interrupt selection of a published checkpoint.
        job = asyncio.create_task(self._save(stream))
        try:
            await asyncio.shield(job)
        except asyncio.CancelledError:
            await job
            raise

    async def _save(self, stream):
        if self.detached:
            return
        raw = (await stream.export_state()).message_history
        for message in raw:
            if isinstance(message, ModelRequest):
                for part in message.parts:
                    if isinstance(part, ToolReturnPart):
                        await self.capture_screenshot(part)
        messages = conversation_messages(raw, self.screenshots)
        if not messages or messages == self.messages:
            return
        await self._ensure_thread()
        thread = await self.store.threads.get(self.thread_id)
        if thread is None or thread.continuation != self.head:
            # A deletion or a concurrent chat edit owns the new head.
            self.detached = True
            return
        if self.composition is None:
            profile = FULL_CONTROL_PROFILE
            composition = ResolvedRunComposition(
                package_prompt_revision="live-mobile-1",
                generation_digest=self.source.source_digest,
                thread_id=self.thread_id,
                thread_configuration_version=thread.configuration.version,
                owner_app_id=self.ctx.app_id,
                inbox_enabled=False,
                can_create_threads=False,
                ask_user_question_mode=None,
                environment_profile=ResolvedEnvironmentProfile(
                    profile_id=profile.profile_id,
                    behavior_digest=canonical_digest(profile.provider_configuration),
                    provider_key=profile.provider_key,
                    adapter_key=profile.adapter_key,
                    provider_configuration=profile.provider_configuration,
                ),
                root=ResolvedAgentNode(
                    source_kind="app",
                    source_id=self.ctx.app_id,
                    roster_name="Live Mobile",
                    **self.guidance,
                    model=ResolvedModelRecipe(
                        model_id=self.resource.id,
                        route=self.resource.route,
                        authentication=self.resource.authentication,
                        model_configuration=self.resource.model_configuration,
                        settings=self.settings,
                    ),
                ),
            )
            self.composition = await self.store.publish_object(
                object_kind=ObjectKind.run_composition,
                object_schema_version="1",
                payload=composition.model_dump(mode="json"),
            )
        continuation = Continuation(
            harness_release=harness_version,
            run_composition=self.composition,
            harness_state=HarnessState.new(thread_id=self.thread_id, message_history=messages),
            excerpt=checkpoint_excerpt(ConversationExcerpt(), messages),
            display=DisplayArchive(tail=import_display_history(messages)),
            created_at=datetime.now(UTC),
        )
        async with checkpoint_lock(self.store.layout.root, self.thread_id):
            replacement = await publish_continuation(self.store.objects, continuation)
            try:
                await self.store.threads.select_continuation(
                    thread_id=self.thread_id,
                    expected=self.head,
                    replacement=replacement,
                    read_model=project_continuation(continuation, messages=messages),
                    excerpt=continuation.excerpt,
                )
            except (StoreConflictError, StoreIntegrityError):
                await remove_continuation(self.store.objects, replacement)
                self.detached = True
                return
            previous = self.head
            self.head = replacement
            self.messages = messages
            if previous is not None:
                await remove_continuation(self.store.objects, previous)
        await self.ctx.host._summary_hub.publish(kind="thread", thread_id=self.thread_id)
        if self.pending_title_version is not None:
            # The display excerpt truncates long requests, including URLs used by HUI for titles.
            text = next((
                part.content for message in messages if isinstance(message, ModelRequest)
                for part in message.parts if isinstance(part, UserPromptPart) and part.content.strip()
            ), None)
            if text is None:
                return
            # Consume the creation version once, even if more turns arrive while the model runs.
            version = self.pending_title_version
            self.pending_title_version = None
            if thread.metadata_version == version:
                self.ctx.start_soon(lambda: self._set_initial_title(text, version))
