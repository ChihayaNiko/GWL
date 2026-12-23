<script setup lang="ts">
import { onMounted, ref } from "vue";
import { api, useWorkshop, type Work } from "./store";
interface Report {
  id: number;
  work: number;
  title: string;
  reason: string;
  detail: string;
  status: string;
}
const emit = defineEmits<{ open: [name: string, work?: Work] }>();
const s = useWorkshop(),
  reports = ref<Report[]>([]),
  busy = ref(false),
  error = ref("");
async function load() {
  if (s.user?.role !== "ADMIN") return;
  try {
    reports.value = (await api<{ items: Report[] }>("api/reports")).items;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
onMounted(load);
async function resolve(r: Report, action: "remove" | "dismiss") {
  if (
    !confirm(
      action === "remove"
        ? "确认下架《" + r.title + "》？"
        : "确认驳回此举报？",
    )
  )
    return;
  busy.value = true;
  error.value = "";
  try {
    await api("api/reports/" + r.id, { action });
    await load();
    await s.reload();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <h2>举报审核</h2>
  <p v-if="s.user?.role !== 'ADMIN'">仅管理员可访问。</p>
  <template v-else
    ><output role="alert">{{ error }}</output>
    <p v-if="!reports.length && !error">暂无举报。</p>
    <section class="review" v-for="r in reports" :key="r.id">
      <h3>{{ r.title }}</h3>
      <p>{{ r.reason }} · {{ r.detail }}</p>
      <div v-if="r.status === 'pending'" class="actions">
        <button
          v-if="s.items.some((a) => a.id === r.work)"
          @click="
            emit(
              'open',
              'preview',
              s.items.find((a) => a.id === r.work),
            )
          "
        >
          预览作品
        </button>
        <button
          class="secondary"
          :disabled="busy"
          @click="resolve(r, 'dismiss')"
        >
          驳回举报
        </button>
        <button class="primary" :disabled="busy" @click="resolve(r, 'remove')">
          下架作品
        </button>
      </div>
      <span v-else>{{ r.status === "remove" ? "已下架" : "已驳回" }}</span>
    </section>
  </template>
</template>
