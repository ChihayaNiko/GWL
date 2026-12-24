<script setup lang="ts">
import { ref, computed, onMounted, nextTick } from "vue";
import { api, useWorkshop } from "./store";
import { validReason } from "./management";
import { dateText } from "./community";

const props = defineProps<{ query: string }>();
const s = useWorkshop();
const path = "api/admin/dead-letters";
const states = {
  pending: "等待补偿",
  parked: "需人工处理",
  invalid: "格式异常",
  recovered: "已补偿",
  dismissed: "已关闭",
};
const routes = {
  history: "历史入库",
  broadcast: "实时广播",
  envelope: "死信登记",
};
const details: Record<string, string> = {
  invalid: "消息格式无效，已隔离，不可重放",
  constraint: "数据库约束冲突",
  database: "数据库写入失败",
  redis: "Redis 发布失败",
  missing: "缺少作者或作品版本",
  unavailable: "作品、对白或作者不可用",
  notStored: "未找到一致的历史记录",
  manual: "管理员已安排重试",
  stored: "已核对历史记录",
  refreshed: "已处理历史刷新",
};
interface Entry {
  id: number;
  route: keyof typeof routes;
  room: string | null;
  state: keyof typeof states;
  attempts: number;
  cause: string;
  outcome: string;
  partitionNo: number;
  offsetNo: number;
  createdAt: string;
  nextAt: string | null;
}
const items = ref<Entry[]>([]),
  enabled = ref(false),
  resolved = ref(false),
  busy = ref(false),
  error = ref(""),
  problem = ref(""),
  reason = ref(""),
  dialog = ref<HTMLDialogElement>(),
  task = ref<{ id: number; action: "retry" | "discard" }>();
const rows = computed(() =>
  items.value.filter((row) =>
    [
      row.room,
      row.id,
      states[row.state],
      routes[row.route],
      details[row.cause],
      details[row.outcome],
    ]
      .join(" ")
      .includes(props.query.trim()),
  ),
);
const more = ref(false);
async function load(append = false) {
  busy.value = true;
  error.value = "";
  try {
    const before = append ? "&before=" + items.value.at(-1)?.id : "";
    const result = await api<{ items: Entry[]; enabled: boolean }>(
      path + "?resolved=" + resolved.value + before,
    );
    enabled.value = result.enabled;
    items.value = append ? [...items.value, ...result.items] : result.items;
    more.value = result.items.length === 100;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(() => load());
async function ask(id: number, action: "retry" | "discard") {
  task.value = { id, action };
  reason.value = problem.value = "";
  await nextTick();
  dialog.value?.showModal();
}
async function submit() {
  if (!task.value || busy.value || !validReason(reason.value)) return;
  busy.value = true;
  try {
    await api(path + "/" + task.value.id, {
      action: task.value.action,
      reason: reason.value.trim(),
    });
    dialog.value?.close();
    s.toast(task.value.action === "retry" ? "已安排一次补偿" : "任务已关闭");
    await load();
  } catch (e) {
    problem.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="actions">
    <button
      v-for="mode in [false, true]"
      :key="String(mode)"
      :disabled="busy"
      :class="resolved === mode ? 'primary' : 'secondary'"
      @click="
        resolved = mode;
        items = [];
        load();
      "
    >
      {{ mode ? "处理记录" : "待处理" }}
    </button>
  </div>
  <p class="muted">
    历史入库失败会自动补写。广播补偿仅刷新本句记录，旧弹幕不会重新滚屏。
  </p>
  <p v-if="!busy && !enabled && !error" class="muted">
    弹幕服务未启用，自动补偿已暂停。
  </p>
  <output role="alert" v-if="error">{{ error }}</output>
  <section v-for="item in rows" :key="item.id" class="review case">
    <div class="dash-head">
      <b
        >#{{ item.id }} · {{ routes[item.route] }} ·
        {{ item.room || "未知房间" }}</b
      >
      <span class="state" :class="{ pending: !resolved }">{{
        states[item.state]
      }}</span>
    </div>
    <p>
      {{ details[item.cause] }}
      <span v-if="item.outcome"> · {{ details[item.outcome] }}</span>
    </p>
    <p class="muted">
      分区 {{ item.partitionNo }} · 偏移 {{ item.offsetNo }} · 已尝试
      {{ item.attempts }} 次 · {{ dateText(item.createdAt) }}
    </p>
    <p v-if="item.nextAt" class="muted">下次尝试 {{ dateText(item.nextAt) }}</p>
    <div v-if="!resolved" class="actions">
      <button
        v-if="item.state === 'parked' && enabled"
        class="primary"
        @click="ask(item.id, 'retry')"
      >
        重新补偿
      </button>
      <button class="secondary" @click="ask(item.id, 'discard')">
        关闭任务
      </button>
    </div>
  </section>
  <button v-if="more" class="secondary" :disabled="busy" @click="load(true)">
    加载更多
  </button>
  <p v-if="busy">正在读取…</p>
  <div v-else-if="!rows.length && !error" class="empty">
    {{ query ? "暂无匹配记录。" : "暂无任务。" }}
  </div>
  <dialog
    ref="dialog"
    aria-labelledby="recovery-title"
    @cancel="busy && $event.preventDefault()"
  >
    <form v-if="task" @submit.prevent="submit">
      <h2 id="recovery-title">
        {{ task.action === "retry" ? "重新补偿" : "关闭任务" }} #{{ task.id }}
      </h2>
      <p>
        {{
          task.action === "retry"
            ? "安排一次重试，失败后仍需人工处理。"
            : "关闭后清除待补偿内容，无法再次重试。"
        }}
      </p>
      <textarea
        v-model="reason"
        aria-label="处理理由"
        maxlength="300"
        placeholder="填写处理理由（1–300 字）"
        required
      />
      <output role="alert">{{ problem }}</output>
      <div class="actions">
        <button
          type="button"
          class="secondary"
          :disabled="busy"
          @click="dialog?.close()"
        >
          取消
        </button>
        <button class="primary" :disabled="busy || !validReason(reason)">
          确认
        </button>
      </div>
    </form>
  </dialog>
</template>
