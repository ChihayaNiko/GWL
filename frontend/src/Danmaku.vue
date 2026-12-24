<script setup lang="ts">
import { computed, ref, watch, onUnmounted } from "vue";
import { api, useWorkshop } from "./store";
import { mergeLine, validMessage, type Message } from "./danmaku";
import DanmakuActions from "./DanmakuActions.vue";
const props = defineProps<{ workId: number; version: number; line: number }>();
const s = useWorkshop(),
  path = "api/works/" + props.workId + "/danmaku";
const enabled = ref(false),
  visible = ref(true),
  settings = ref(false),
  history = ref(false),
  online = ref<number>(),
  opacity = ref(90),
  speed = ref(1),
  items = ref<Message[]>([]),
  draft = ref(""),
  busy = ref(false),
  feedback = ref(""),
  failed = ref(false);
const silent = new Set<string>();
const latest = computed(() =>
  items.value.filter((item) => !silent.has(item.id)).slice(-3),
);
let socket: WebSocket | undefined,
  refresh: number | undefined,
  retry: number | undefined,
  stopped = false,
  attempt = 0,
  request = 0;
const deleted = new Set<string>();
let disabled = false;
function merge(incoming: Message[] = []) {
  items.value = mergeLine(props.line, items.value, incoming, deleted);
}
function remove(id: string) {
  deleted.add(id);
  merge();
}
async function load(quiet = false) {
  const n = ++request;
  try {
    const result = await api<{ enabled: boolean; items: Message[] }>(
      path + "?version=" + props.version + "&line=" + props.line,
    );
    if (stopped || n !== request) return;
    enabled.value = result.enabled;
    disabled = !result.enabled;
    failed.value = false;
    if (!enabled.value) {
      socket?.close();
      return;
    }
    if (quiet) {
      const current = new Set(items.value.map((item) => item.id));
      for (const item of result.items)
        if (!current.has(item.id)) silent.add(item.id);
    }
    merge(result.items);
    if (!socket && retry === undefined) connect();
  } catch {
    if (n === request) failed.value = true;
  }
}
function reconnect() {
  online.value = undefined;
  socket = undefined;
  if (!stopped && enabled.value)
    retry = window.setTimeout(
      () => {
        retry = undefined;
        if (enabled.value) connect();
      },
      Math.min(15000, 1000 * 2 ** attempt++),
    );
}
function connect() {
  try {
    const ws = new WebSocket(
      (location.protocol === "https:" ? "wss://" : "ws://") +
        location.host +
        "/ws/danmaku/" +
        props.workId +
        "/" +
        props.version,
    );
    socket = ws;
    ws.onopen = () => {
      attempt = 0;
      items.value = [];
      load();
    };
    ws.onclose = reconnect;
    ws.onmessage = (event) => {
      let data;
      try {
        data = JSON.parse(event.data);
      } catch {
        return;
      }
      if (typeof data?.online === "number") online.value = data.online;
      if (data?.refresh === props.line && refresh === undefined) {
        const line = props.line;
        refresh = window.setTimeout(() => {
          refresh = undefined;
          if (!stopped && props.line === line) load(true);
        }, 350);
      }
      if (data?.deleted) remove(data.deleted);
      if (Array.isArray(data?.items)) merge(data.items);
    };
  } catch {
    reconnect();
  }
}
watch(
  () => props.line,
  () => {
    items.value = [];
    clearTimeout(refresh);
    refresh = undefined;
    silent.clear();
    draft.value = "";
    feedback.value = "";
    if (!disabled) load();
  },
  { immediate: true },
);
onUnmounted(() => {
  stopped = true;
  clearTimeout(retry);
  clearTimeout(refresh);
  socket?.close();
});
let pending:
  | { requestId: string; line: number; text: string; version: number }
  | undefined;
async function send() {
  const user = s.user,
    text = draft.value.trim(),
    line = props.line;
  if (!user || !validMessage(text) || busy.value) return;
  busy.value = true;
  feedback.value = "";
  try {
    if (!pending || pending.line !== line || pending.text !== text)
      pending = {
        requestId: crypto.randomUUID(),
        line,
        text,
        version: props.version,
      };
    const result = await api<Pick<Message, "id" | "seq">>(path, pending);
    pending = undefined;
    if (line !== props.line) return;
    merge([{ ...result, text, line, user: user.id, nickname: user.nickname }]);
    draft.value = "";
    feedback.value = "已发送";
  } catch (e) {
    if (props.line === line) feedback.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section v-if="enabled" class="dm" aria-label="弹幕" @keydown.stop>
    <div
      v-if="visible"
      class="sky"
      aria-hidden="true"
      :style="{ opacity: opacity / 100 }"
    >
      <div
        v-for="item in latest"
        :key="item.id"
        class="flight"
        :style="{ animationDuration: 9 / speed + 's' }"
      >
        <span>{{ item.text }}</span>
      </div>
    </div>
    <div class="tools">
      <button :aria-pressed="visible" @click="visible = !visible">
        弹幕{{ visible ? "开" : "关" }}
      </button>
      <span class="presence" :class="{ live: online !== undefined }">{{
        online === undefined ? "正在连接…" : online + " 人在线"
      }}</span>
      <button :aria-expanded="settings" @click="settings = !settings">
        设置
      </button>
      <button :aria-expanded="history" @click="history = !history">
        本句记录 · {{ items.length }}
      </button>
    </div>
    <div v-if="settings" class="tools">
      <label
        >不透明度 {{ opacity }}%<input
          type="range"
          min="20"
          max="100"
          step="5"
          v-model.number="opacity"
      /></label>
      <label
        >速度<select v-model.number="speed">
          <option v-for="n in [0.5, 1, 1.5, 2]" :key="n" :value="n">
            {{ n }}×
          </option>
        </select></label
      >
    </div>
    <form v-if="s.user" @submit.prevent="send">
      <input
        v-model="draft"
        :disabled="busy"
        aria-label="发送弹幕"
        :placeholder="'在第 ' + (line + 1) + ' 句发送弹幕'"
        @input="feedback = ''"
      />
      <span>{{ [...draft.trim()].length }}/80</span>
      <button class="primary" :disabled="busy || !validMessage(draft.trim())">
        发送
      </button>
    </form>
    <span v-else>登录后可发送和举报弹幕</span>
    <div role="status">
      {{
        feedback ||
        (draft.trim() && !validMessage(draft.trim())
          ? "限 80 字，请勿发送链接、标记或控制字符。"
          : "")
      }}
    </div>
    <button v-if="failed" @click="load()">记录加载失败，点击重试</button>
    <div v-if="history" class="records">
      <div v-if="!items.length">这一句还没有弹幕</div>
      <article v-for="item in [...items].reverse()" :key="item.id">
        <div>
          <b>{{ item.nickname }}</b>　{{ item.text }}
        </div>
        <DanmakuActions
          :item="item"
          @done="$event === 'delete' && remove(item.id)"
        />
      </article>
    </div>
  </section>
</template>
<style scoped>
.dm {
  font-size: 13px;
  color: #555a75;
  background: #f7f8fe;
  padding: 10px clamp(12px, 4vw, 24px);
}
.sky {
  position: absolute;
  inset: 0 0 auto;
  height: min(28vh, 220px);
  overflow: hidden;
  pointer-events: none;
  display: grid;
  align-content: center;
  gap: 5px;
  container-type: inline-size;
}
.flight {
  width: max-content;
  animation: drift linear both;
}
.flight span {
  display: block;
  background: #181735b8;
  border: 1px solid #ffffff40;
  color: white;
  font-size: 16px;
  border-radius: 20px;
  padding: 2px 14px;
}
@keyframes drift {
  from {
    transform: translateX(100cqw);
  }
  to {
    transform: translateX(-100%);
  }
}
@media (max-width: 800px) {
  .sky {
    height: 18vh;
  }
}
@media (prefers-reduced-motion: reduce) {
  .flight {
    animation: none;
    max-width: 95%;
    margin: auto;
  }
  .flight span {
    white-space: nowrap;
    text-overflow: ellipsis;
    overflow: hidden;
  }
}
.tools,
form,
article {
  display: flex;
  gap: 6px;
  align-items: center;
  flex-wrap: wrap;
}
.tools {
  margin-bottom: 6px;
}
.tools button {
  border-radius: 8px;
  padding: 4px 7px;
}
.tools button[aria-pressed="true"],
.tools button[aria-expanded="true"] {
  background: #e7e3ff;
  color: #533bc2;
}
.presence {
  margin-right: auto;
}
.live::before {
  content: "";
  display: inline-block;
  border-radius: 50%;
  width: 7px;
  height: 7px;
  background: #139874;
  margin-right: 5px;
}
.dm form {
  flex-wrap: nowrap;
  background: white;
  border: 1px solid #e4e3f4;
  border-radius: 12px;
  padding: 3px 3px 3px 10px;
}
.dm input,
.dm select {
  margin: 0;
  padding: 4px;
  border: 0;
  width: auto;
  accent-color: #6754e8;
}
.dm form input {
  min-width: 0;
  flex: 1;
  cursor: text;
}
.dm form button {
  padding: 6px 14px;
  font-size: 14px;
}
.records {
  max-height: 170px;
  overflow: auto;
  overscroll-behavior: contain;
}
article {
  justify-content: space-between;
  border-top: 1px solid #e4e3f4;
  padding: 7px 0;
  overflow-wrap: anywhere;
}
article b {
  color: #6656cf;
}
</style>
