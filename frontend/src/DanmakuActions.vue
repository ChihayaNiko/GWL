<script setup lang="ts">
import { ref } from "vue";
import { api, useWorkshop } from "./store";
import type { Message } from "./danmaku";
const props = defineProps<{
  item: Pick<Message, "id" | "user" | "nickname">;
  review?: boolean;
}>();
const emit = defineEmits<{ done: [action: string] }>();
const s = useWorkshop(),
  busy = ref(false),
  feedback = ref("");
const labels = {
  report: "举报",
  delete: "删除",
  mute: "禁言 1 小时",
  dismiss: "驳回举报",
};
async function act(action: keyof typeof labels) {
  const reason = window
    .prompt(
      labels[action] + " · " + props.item.nickname + "\n请填写理由（1–200 字）",
    )
    ?.trim();
  if (reason === undefined) return;
  if (!reason || [...reason].length > 200) {
    feedback.value = "请填写 1–200 字的理由";
    return;
  }
  busy.value = true;
  try {
    await api("api/danmaku/" + props.item.id + "/" + action, { reason });
    feedback.value = labels[action] + "成功";
    emit("done", action);
  } catch (e) {
    feedback.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div v-if="s.user" class="dm-actions">
    <button
      v-if="!review && item.user !== s.user.id"
      :disabled="busy"
      @click="act('report')"
    >
      举报
    </button>
    <button v-if="review" :disabled="busy" @click="act('dismiss')">
      驳回举报
    </button>
    <button
      v-if="item.user === s.user.id || s.user.role === 'ADMIN'"
      :disabled="busy"
      @click="act('delete')"
    >
      删除
    </button>
    <button
      v-if="item.user !== s.user.id && s.user.role === 'ADMIN'"
      :disabled="busy"
      @click="act('mute')"
    >
      禁言 1 小时
    </button>
    <span role="status">{{ feedback }}</span>
  </div>
</template>
<style scoped>
.dm-actions {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  color: #6656cf;
  font-size: 13px;
}
.dm-actions button {
  padding: 3px 5px;
  background: #f5f4ff;
  border-radius: 6px;
}
</style>
