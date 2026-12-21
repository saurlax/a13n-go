import { createElement as h, defineApp, useApp, useEffect, useHostContext, useRef, useState } from "@a13n/harness-ui";

function Phone() {
  return h("svg", { viewBox: "0 0 24 24", width: 18, height: 18, fill: "none", stroke: "currentColor", strokeWidth: 2 },
    h("rect", { x: 5, y: 2, width: 14, height: 20, rx: 3 }),
    h("path", { d: "M10 18h4" }));
}

const border = "1px solid #8884";
const field = { background: "transparent", border, borderRadius: 12, padding: 12, minWidth: 0, width: "100%" };
const row = { display: "flex", alignItems: "center", gap: 10 };
const button = { padding: "10px 16px", borderRadius: 12, background: "#5145cd", color: "white", fontWeight: 550 };
const phases = {
  idle: ["未连接", "Offline"], connecting: ["连接中", "Connecting"], live: ["已连接", "Live"],
  permission: ["等待语音授权", "Waiting for permission"],
  closing: ["断开中", "Closing"],
};

function LiveMobile() {
  const app = useApp();
  const zh = useHostContext().language.startsWith("zh");
  const t = (cn, en) => zh ? cn : en;
  const [models, setModels] = useState(null);
  const [model, setModel] = useState("");
  const [phase, setPhase] = useState("idle");
  const [mic, setMic] = useState(null);
  const [lines, setLines] = useState([]);
  const [draft, setDraft] = useState("");
  const [error, setError] = useState("");
  const connection = useRef(null);
  const transcript = useRef(null);
  const append = (type, text) => setLines(old => [...old, { type, text }]);

  useEffect(() => {
    const controller = new AbortController();
    app.request("models", { signal: controller.signal }).then(async response => {
      if (!response.ok) throw new Error();
      const choices = await response.json();
      setModels(choices);
      setModel(choices[0]?.id ?? "");
    }).catch(() => {
      if (!controller.signal.aborted) setError(t("无法读取模型列表", "Could not load models"));
    });
    return () => {
      controller.abort();
      const active = connection.current;
      connection.current = null;
      active?.controller.abort();
      active?.socket?.close();
    };
  }, []);
  useEffect(() => {
    if (transcript.current) transcript.current.scrollTop = transcript.current.scrollHeight;
  }, [lines]);

  async function start(voice) {
    if (connection.current || !model) return;
    setPhase("connecting");
    setMic(null);
    setLines([]);
    setError("");
    const active = { controller: new AbortController() };
    connection.current = active;
    try {
      const socket = await app.connectWebSocket("live", { signal: active.controller.signal });
      if (connection.current !== active) return socket.close();
      active.socket = socket;
      socket.onmessage = event => {
        if (connection.current !== active) return;
        const message = JSON.parse(event.data);
        if (message.type === "ready") setPhase(voice ? "permission" : "live");
        else if (message.type === "mic") {
          setMic(message);
          setPhase("live");
        } else if (message.type === "voice_unavailable") {
          setError(t("语音未启动，请检查麦克风和通知权限", "Voice did not start. Check microphone and notification permissions."));
        }
        else if (message.type === "error") setError(t("请检查实时模型和额度", "Check the realtime model and quota") + " (" + message.text + ")");
        else if (message.text) append(message.type, message.text);
      };
      socket.onclose = event => {
        if (connection.current !== active) return;
        connection.current = null;
        setPhase("idle");
        setMic(null);
        if (event.code === 4404) setError(t("连接实时模型超时", "Realtime connection timed out"))
        else if (event.code === 4408) setError(t("会话已到期", "Session expired"));
        else if (event.code === 4409) setError(t("会话占用或插件未启用", "Session busy or plugin disabled"));
        else if (event.code !== 1000) setError(old => old || t("连接断开", "Connection lost"));
      };
      socket.send(JSON.stringify({ model, voice }));
    } catch {
      if (connection.current !== active) return;
      connection.current = null;
      setPhase("idle");
      setError(t("无法连接 Live Mobile", "Could not connect to Live Mobile"));
    }
  }

  function end() {
    const active = connection.current;
    if (!active) return;
    if (active.socket?.readyState === WebSocket.OPEN && phase !== "connecting") {
      setPhase("closing");
      active.socket.send(JSON.stringify({ type: "stop" }));
    } else {
      connection.current = null;
      active.controller.abort();
      active.socket?.close();
      setPhase("idle");
    }
  }

  function send(event) {
    event.preventDefault();
    const socket = connection.current?.socket;
    if (phase !== "live" || !draft.trim() || socket?.readyState !== WebSocket.OPEN) return;
    socket.send(JSON.stringify({ type: "text", text: draft.trim() }));
    append("user", draft.trim());
    setDraft("");
  }

  const idle = phase === "idle";
  const canSend = phase === "live" && !!draft.trim();
  return h("section", { style: { maxWidth: 640, margin: "auto", padding: 20, lineHeight: 1.55, overflowY: "auto", height: "100%" } },
    h("header", { style: { ...row, justifyContent: "space-between", marginBottom: 12 } },
      h("h1", { style: { fontSize: 23, fontWeight: 650 } }, "Live Mobile"),
      h("span", { role: "status", style: { fontSize: 13, color: phase === "live" ? "#059669" : "inherit" } }, t(...phases[phase]))),
    h("p", { style: { opacity: .74, fontSize: 14, marginBottom: 16 } },
      t("实时会话最长 3 分钟。授权后，模型可读取一个应用的控件，最长 2 分钟。", "Live sessions last up to 3 minutes. Approve one app to share its visible controls with the model for up to 2 minutes.")),
    models?.length ? h("div", { style: row },
      h("select", { value: model, disabled: !idle, style: { ...field, flex: 1 }, "aria-label": t("实时模型", "Realtime model"), onChange: e => setModel(e.target.value) },
        models.map(m => h("option", { key: m.id, value: m.id }, m.name))),
      idle && h("button", { style: { ...button, padding: "10px 12px" }, onClick: () => start(true) },
        t("语音", "Voice")),
      h("button", { style: { ...button, padding: "10px 12px", background: idle ? button.background : "#ae3446" }, disabled: phase === "closing", onClick: idle ? () => start(false) : end },
        idle ? t("连接", "Connect") : t("结束", "End"))) :
      models && h("p", null, t("请先启用插件并在 HUI 模型设置中添加 OpenAI Realtime 或 Gemini Live。", "Enable the plugin and add an OpenAI Realtime or Gemini Live model in HUI settings.")),
    mic !== null && h("div", { style: { ...row, justifyContent: "space-between", marginTop: 12 } },
      h("span", { role: "status" }, mic.paused ? t("已暂停，请从胶囊继续", "Paused. Resume from the capsule.") : mic.muted ? t("麦克风已静音", "Microphone muted") : t("正在聆听", "Listening")),
      !mic.paused && h("button", { style: button, onClick: () => {
        const socket = connection.current?.socket;
        if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ type: "toggle_mic" }));
      } }, mic.muted ? t("取消静音", "Unmute") : t("静音", "Mute"))),
    error && h("p", { role: "alert", style: { color: "#dc4545", marginTop: 12 } }, error),
    h("div", { ref: transcript, role: "log", style: { marginBlock: 18, maxHeight: "42vh", overflowY: "auto", overflowWrap: "anywhere" } },
      lines.map(({ type, text }, key) => h("div", { key, style: {
        width: "fit-content", maxWidth: "94%", marginBottom: 8, whiteSpace: "pre-wrap",
        marginInlineStart: type === "user" ? "auto" : 0, padding: type === "tool" ? "1px 0" : "9px 12px",
        background: type === "user" ? "#7667ff22" : type === "assistant" ? "#8881" : "transparent",
        borderRadius: 14, fontSize: type === "tool" ? 13 : 15, opacity: type === "tool" ? .7 : 1,
      } }, text))),
    h("form", { onSubmit: send },
      h("textarea", { value: draft, maxLength: 4096, style: field, rows: 3, onChange: e => setDraft(e.target.value),
        placeholder: t("输入要在这部手机上完成的任务…", "What should I do on this phone?") }),
      h("div", { style: { ...row, justifyContent: "space-between", marginTop: 8 } },
        h("small", { style: { opacity: .7 } }, t("离开页面即结束会话", "Leaving this page ends Live")),
        h("button", { type: "submit", disabled: !canSend, style: { ...button, opacity: canSend ? 1 : .45 } }, t("发送", "Send")))),
    h("details", { style: { borderTop: border, marginTop: 20, paddingTop: 14 } },
      h("summary", null, t("如何控制手机", "Using phone controls")),
      h("p", { style: { marginTop: 10 } }, t(
        "语音模式需要麦克风和通知权限。切换应用后仍可对话。最右侧按钮暂停手机操作并静音，继续时恢复之前的麦克风状态。展开后点红色方块，同时结束共享和语音。返回 Go 后可继续对话，点击结束或使用通知停止。",
        "Voice requires microphone and notification permissions. Keep talking in other apps. The rightmost button pauses actions and mutes input. Resume restores the previous microphone state. Expand the capsule and tap the red square to end sharing and voice. Voice stays on when returning to Go. Tap End or use the notification to stop.")),
      h("p", { style: { marginTop: 10 } }, t(
        "在系统无障碍设置开启 a13n Go Live Mobile。核对包名后，选控制自动导航和输入，或引导只读。拖动 Logo 移动胶囊。长文字自动滚动，点文字展开或收起。触摸应用暂停，三角形继续。展开后点勾号确认，点红色方块停止共享。普通对话也可使用手机工具。",
        "Enable a13n Go Live Mobile in Android accessibility settings. Verify the package. Choose Control to automate navigation and typing or Guide to read only. Drag the logo to move. Long labels scroll automatically. Tap the text to expand or collapse. Touch the app to pause. Tap play to resume. Expand to approve with the check mark or stop sharing with the red square. Phone tools also work in regular chats."))));
}

export default defineApp({
  sidebarItems: [{ pageId: "live-mobile", label: { en: "Mobile", zh: "手机" }, icon: Phone }],
  pages: [{ id: "live-mobile", label: { en: "Live Mobile" }, icon: Phone, component: LiveMobile }],
});
