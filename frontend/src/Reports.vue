<script setup lang="ts">
import { ref, watch } from "vue";
import { api, useWorkshop } from "./store";
import { dateText } from "./community";
import { outcomes, type Report } from "./management";
defineEmits<{ open: [name: string] }>();
const s = useWorkshop(),
  items = ref<Report[]>([]),
  error = ref(""),
  busy = ref(false);
async function load() {
  items.value = [];
  error.value = "";
  const id = s.user?.id;
  if (!id) return;
  busy.value = true;
  try {
    const result = await api<{ items: Report[] }>("api/my-reports");
    if (id === s.user?.id) items.value = result.items;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
watch(() => s.user?.id, load, { immediate: true });
</script>
<template>
  <div class="dashboard">
    <div class="dash-head">
      <h2>我的举报</h2>
      <button v-if="s.user" class="secondary" :disabled="busy" @click="load">
        刷新记录
      </button>
    </div>
    <div v-if="!s.user" class="empty">
      登录后查看举报和版权申诉进度<button
        class="primary"
        @click="$emit('open', 'login')"
      >
        登录
      </button>
    </div>
    <p v-else-if="error" role="alert">{{ error }}</p>
    <p v-else-if="busy">正在读取记录…</p>
    <div v-else-if="!items.length" class="empty">
      暂无举报记录。你可以在作品详情中提交举报或版权申诉。
    </div>
    <section v-else v-for="r in items" :key="r.id" class="review case">
      <div class="dash-head">
        <h3>{{ r.title }}</h3>
        <span class="state" :class="{ pending: r.status === 'pending' }">{{
          outcomes[r.status]
        }}</span>
      </div>
      <p class="muted">
        {{ r.reason }} ·
        {{ r.createdAt ? dateText(r.createdAt) : "历史记录" }} · #{{ r.id }}
      </p>
      <p v-if="r.version">
        举报时 v{{ r.version }} ·
        {{
          r.rights === "original"
            ? "原创声明"
            : r.rights === "licensed"
              ? "已获授权声明"
              : "未记录版权声明"
        }}
      </p>
      <p>{{ r.detail }}</p>
      <div class="decision" v-if="r.status !== 'pending'">
        处理理由　{{ r.decision || "未记录" }}
      </div>
    </section>
  </div>
</template>
