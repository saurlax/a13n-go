import { Button, ModalFrame, Select, SelectTrigger, SelectValue, SelectPopup, SelectItem, SettingsRow, SettingsSection, Switch, createElement as h, defineApp, useApp, useEffect, useHostContext, useRef, useState } from "@a13n/harness-ui";

function Phone() {
  return h("svg", { viewBox: "0 0 24 24", width: 18, height: 18, fill: "none", stroke: "currentColor", strokeWidth: 2 },
    h("rect", { x: 5, y: 2, width: 14, height: 20, rx: 3 }),
    h("path", { d: "M10 18h4" }));
}

function Mobile() {
  const app = useApp();
  const { language } = useHostContext();
  const zh = language.startsWith("zh");
  const t = (cn, en) => zh ? cn : en;
  const [models, setModels] = useState(null);
  const [model, setModel] = useState("");
  const [phase, setPhase] = useState("idle");
  const [reply, setReply] = useState("");
  const [playback, setPlayback] = useState(false);
  const [error, setError] = useState("");
  const connection = useRef(null);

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
  async function start() {
    if (connection.current || !model) return;
    setReply("");
    setPhase("permission");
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
        if (message.type === "connecting") setPhase("connecting");
        else if (message.type === "assistant") setReply(message.text);
        else if (message.type === "mic") {
          setPhase("live");
        } else if (message.type === "voice_unavailable") {
          setError(t("未能启动，请检查无障碍、麦克风、通知和屏幕共享权限", "Check accessibility, microphone, notifications and screen sharing."));
        } else if (message.type === "error") setError(t("请检查实时模型和额度", "Check the realtime model and quota") + " (" + message.text + ")");
      };
      socket.onclose = event => {
        if (connection.current !== active) return;
        connection.current = null;
        setPhase("idle");
        if (event.code === 4400) setError(t("请检查模型是否支持所选输出方式", "Check the selected model's output capabilities."));
        else if (event.code === 4404) setError(t("连接实时模型超时", "Realtime connection timed out"))
        else if (event.code === 4408) setError(t("等待会话启动超时", "Session setup timed out"));
        else if (event.code === 4409) setError(t("会话占用或插件未启用", "Session busy or plugin disabled"));
        else if (event.code !== 1000) setError(old => old || t("连接断开", "Connection lost"));
      };
      socket.send(JSON.stringify({ model, voice: true, playback, language }));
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

  const idle = phase === "idle";
  const busy = phase === "closing";
  return h("section", { style: { maxWidth: 640, margin: "auto", padding: 20, lineHeight: 1.55, overflowY: "auto", height: "100%" } },
    idle && !models && !error && h("p", { role: "status" }, t("正在加载模型…", "Loading models…")),
    models?.length > 0 && h("div", { style: { display: "grid", gap: 18 } },
      h(SettingsSection, { title: "Live Mobile" },
        h(SettingsRow, { label: t("实时模型", "Realtime model"), stackOnNarrow: false },
          h(ModalFrame, {
            trigger: h(Button, { disabled: !idle, variant: "ghost" }, models.find(m => m.id === model)?.name, " ›"),
            title: t("Live Mobile 设置", "Live Mobile settings"), closeLabel: t("关闭", "Close"),
          },
            h(Select, { value: model, onValueChange: setModel, items: models.map(m => ({ value: m.id, label: m.name })) },
              h(SelectTrigger, { "aria-label": t("实时模型", "Realtime model"), style: { width: "100%" } }, h(SelectValue)),
              h(SelectPopup, null, models.map(m => h(SelectItem, { key: m.id, value: m.id }, m.name)))),
            h(SettingsRow, { label: t("播放语音回复", "Play spoken replies"), controlId: "mobile-playback", stackOnNarrow: false },
              h(Switch, { id: "mobile-playback", checked: playback, onCheckedChange: setPlayback }))))),
      h(Button, { onClick: idle ? start : end, loading: busy, disabled: busy || !model, style: { width: "100%", minHeight: 46, borderRadius: 24 } },
        idle ? t("启动 Live Mobile", "Start Live Mobile") : phase === "live" ? t("结束 Live Mobile", "End Live Mobile") : t("取消启动", "Cancel startup"))),
    idle && models?.length === 0 && h("p", null, t("请启用插件并在 HUI 模型设置中添加 OpenAI Realtime 或 Gemini Live。", "Enable the plugin and add an OpenAI Realtime or Gemini Live model in HUI settings.")),
    !idle && reply && h("p", { role: "status" }, reply),
    error && h("p", { role: "alert", style: { marginTop: 12 } }, error));
}

const label = { en: "Mobile", zh: "手机" };
export default defineApp({
  sidebarItems: [{ pageId: "live-mobile", label, icon: Phone }],
  pages: [{ id: "live-mobile", label, icon: Phone, component: Mobile }],
});
