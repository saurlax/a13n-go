package com.saurlax.a13ngo.hui

import java.net.URI
import java.util.UUID
import kotlinx.serialization.json.*

data class HuiProvider(
    val id: String, val label: String, val models: List<HuiChoice>, val defaultModel: String, val baseUrl: String?,
    val account: String?, val methods: List<String>, val managed: Boolean, val discovery: Boolean, val sources: Boolean,
)
data class HuiLogin(
    val id: String, val state: String, val method: String, val url: String?, val code: String?, val message: String?,
)
class HuiSource(val label: String, val selected: Boolean, val select: suspend () -> Unit)
data class HuiAccount(val sources: List<HuiSource>, val ready: Boolean, val pending: HuiLogin?, val models: List<HuiChoice>, val accounts: List<HuiChoice>)
private fun JsonObject.models() = array("models").map { HuiChoice(it.required("value"), it.required("label")) }

suspend fun HuiClient.providers(): List<HuiProvider> = jsonRequest("/api/models/choices").array("connections").mapNotNull {
    val account = it.obj("account")
    if (it.string("authentication") != "api_key" && account == null) return@mapNotNull null
    HuiProvider(it.required("id"), it.required("label"), it.models(), it.string("default_model").orEmpty(),
        if (it.bool("supports_base_url")) it.string("base_url").orEmpty() else null,
        account?.required("provider"), account?.get("login_methods")?.jsonArray?.map { method -> method.jsonPrimitive.content }.orEmpty(),
        account?.bool("managed_accounts") == true, account?.bool("model_discovery") == true, account?.bool("source_selection") == true)
}

suspend fun HuiClient.keyReferences() = jsonArrayRequest("/api/auth/keys").map { it.jsonObject.required("credential_ref") }

suspend fun HuiClient.saveKey(reference: String, secret: String) {
    require(secret.isNotBlank()) { "Enter an API key." }
    val body = buildJsonObject { put("credential_ref", reference); put("key", secret) }
    jsonRequest("/api/auth/keys", body.toString(), "PUT")
}

private fun JsonObject.login(): HuiLogin {
    val url = string("verification_url")?.takeIf {
        val parsed = try { URI(it) } catch (_: java.net.URISyntaxException) { return@takeIf false }
        parsed.scheme == "https" && !parsed.host.isNullOrBlank() && parsed.userInfo == null
    }
    return HuiLogin(required("session_id"), required("state"), required("method"), url, string("user_code"), string("message"))
}

suspend fun HuiClient.account(provider: HuiProvider): HuiAccount {
    val id = requireNotNull(provider.account)
    val path = "/api/auth/accounts/" + encodePath(id)
    val rows = if (provider.managed) jsonRequest("/api/subscriptions").array("accounts").filter {
        it.obj("account")?.string("provider") == id
    } else emptyList()
    val ready = if (provider.managed) rows.any {
        it.obj("account")?.bool("enabled") == true && it.obj("authentication")?.bool("usable") == true
    } else jsonRequest(path).bool("usable")
    val pending = optionalObject("/api/auth/logins")?.takeIf {
        it.string("provider") == id && it.string("state") in setOf("starting", "waiting")
    }?.login()
    val models = if (ready && provider.discovery) {
        jsonPostArray("$path/models").map { HuiChoice(it.jsonObject.required("value"), it.jsonObject.required("label")) }
    } else emptyList()
    val accounts = rows.filter { it.obj("authentication")?.bool("usable") != true }.map {
        val item = it.getValue("account").jsonObject
        HuiChoice(item.required("id"), item.required("name"))
    }
    val sources = if (provider.sources) jsonArrayRequest("$path/sources").map { element ->
        val item = element.jsonObject
        val selection = item.getValue("selection").jsonObject
        HuiSource(item.required("label"), item.bool("selected")) {
            jsonRequest("$path/selection", selection.toString(), "PUT")
        }
    } else emptyList()
    return HuiAccount(sources, ready, pending, models, accounts)
}

suspend fun HuiClient.login(provider: HuiProvider, method: String, existing: String?): HuiLogin {
    val id = requireNotNull(provider.account)
    require(method in provider.methods)
    val account = if (provider.managed && existing == null) {
        val body = buildJsonObject { put("provider", id); put("name", provider.label) }
        jsonRequest("/api/subscriptions/accounts", body.toString()).required("id")
    } else existing
    val login = buildJsonObject {
        put("provider", id)
        put("method", method)
        account?.let { put("account_id", it) }
    }
    return jsonRequest("/api/auth/logins", login.toString()).login()
}

suspend fun HuiClient.loginStatus(session: String, callback: String? = null, cancel: Boolean = false): HuiLogin {
    val path = "/api/auth/logins/" + encodePath(session)
    return when {
        cancel -> jsonRequest(path, method = "DELETE")
        callback != null -> jsonRequest("$path/callback", buildJsonObject { put("callback_url", callback) }.toString())
        else -> jsonRequest(path)
    }.login()
}

/** Only the preview and a reference leave the client. The submitted key is never embedded in a recipe. */
class HuiSetupPlan internal constructor(
    val files: List<String>, val projectEnvironment: String?, val environment: String?, val project: String?, val agent: String?,
    val previousAgent: String?, val reference: String?, val publish: suspend (String?, () -> Unit) -> Unit,
)

private data class Review(
    val scope: String, val files: JsonObject, val projectEnvironment: String?, val primaryName: String?, val environment: String?, val project: String?,
    val agent: String?, val previousAgent: String?, val fresh: Boolean,
)

private suspend fun HuiClient.review(selection: JsonObject, initial: Boolean): Review {
    val status = jsonRequest("/api/setup")
    check(status.bool("needed") == initial) { "Workspace setup changed. Refresh and review again." }
    val preview = jsonRequest("/api/setup/preview", selection.toString())
    if (initial) check(preview.required("agent_id") == "agent-primary") { "Unexpected default agent. Refresh setup." }
    val project = status.string("default_project")
    val overrides = if (project != null && initial) {
        jsonArrayRequest("/api/projects").single { it.jsonObject.string("project_id") == project }.jsonObject.obj("defaults")
    } else null
    return Review(status.required("draft_scope"), preview.getValue("files").jsonObject,
        overrides?.string("environment_profile"), status.obj("agents")?.string("agent-primary"),
        if (!initial) null else if (status.bool("fresh")) "environment-native" else status.required("environment_profile"),
        project, overrides?.string("agent") ?: preview.string("agent_id"), status.string("default_agent"), status.bool("fresh"))
}

suspend fun HuiClient.prepareSetup(
    provider: HuiProvider, model: String, baseUrl: String?, saved: String?, initial: Boolean,
): HuiSetupPlan {
    val newRef = if (provider.account == null && saved == null) "key-" + UUID.randomUUID() else null
    val request = buildJsonObject {
        put("connection", provider.id)
        put("model_id", model)
        baseUrl?.takeIf { it.isNotBlank() }?.let { put("base_url", it) }
        if (provider.account == null) put("authentication", buildJsonObject {
            put("kind", "api_key")
            put("credential_ref", saved ?: newRef)
        })
    }
    val recipe = jsonRequest("/api/models/prepare", request.toString())
    val status = jsonRequest("/api/setup")
    val fresh = initial && status.bool("fresh")
    val selection = buildJsonObject {
        put("model", JsonObject(recipe - "pricing"))
        put("environment_profile", "environment-native")
        put("configure_workspace", fresh)
        put("set_as_default", initial)
        if (initial) {
            put("default_agent", "agent-primary")
            put("connect_default", true)
            if (fresh) put("include_default_subagents", true)
            else { put("enable_live", false); put("enable_dictation", false) }
        } else {
            put("new_model_id", "model-" + UUID.randomUUID())
            put("new_model_name", (provider.label + " · " + model).take(128))
        }
    }
    val approved = review(selection, initial)
    check(!initial || fresh == approved.fresh) { "Workspace changed. Review setup again." }
    var keySaved = false
    suspend fun unchanged() {
        check(review(selection, initial) == approved) { "Workspace changed. Review setup again." }
    }
    return HuiSetupPlan(approved.files.keys.sorted(), approved.projectEnvironment, approved.environment, approved.project, approved.agent,
        approved.previousAgent, newRef) { secret, onSaved ->
        unchanged()
        if (newRef != null && !keySaved) {
            saveKey(newRef, secret.orEmpty())
            keySaved = true
            onSaved()
            unchanged()
        }
        val result = jsonRequest("/api/setup/apply", buildJsonObject { put("selection", selection) }.toString())
        check(result.bool("completed")) { result.string("error_message") ?: "Setup did not finish. Review the workspace." }
    }
}
