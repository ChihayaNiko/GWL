<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { api, useWorkshop } from "./store";
import { connectWorks } from "./insights";
import Landscape from "./Landscape.vue";
const props = defineProps<{ workId?: number }>();
const s = useWorkshop(),
  error = ref(""),
  busy = ref(false),
  rows = ref<{ id: number; reason: string }[]>([]);
const list = computed(() => connectWorks(rows.value, s.items));
let seq = 0;
async function load() {
  const n = ++seq;
  error.value = "";
  busy.value = true;
  try {
    const r = await api<{ items: typeof rows.value }>(
      "api/recommendations" + (props.workId ? "?workId=" + props.workId : ""),
    );
    if (n === seq) rows.value = r.items;
  } catch (e) {
    if (n === seq) error.value = (e as Error).message;
  } finally {
    if (n === seq) busy.value = false;
  }
}
watch([() => s.user?.id, () => s.items, () => props.workId], load, {
  immediate: true,
});
</script>
<template>
  <section class="suggestions">
    <div class="dash-head">
      <h3>{{ workId ? "相似作品" : "为你推荐" }}</h3>
      <RouterLink to="/rankings">查看排行榜 →</RouterLink>
    </div>
    <p v-if="!workId" class="muted">
      {{
        s.user
          ? "根据点赞、收藏和关注推荐，偏好不足时展示热门作品和新作。"
          : "先看看热门作品和新作。登录后，你的点赞、收藏和关注会影响推荐。"
      }}
    </p>
    <div class="empty" v-if="error">
      {{ error }}<button @click="load">重试</button>
    </div>
    <div class="picks" v-else-if="list.length">
      <RouterLink
        class="pick"
        v-for="row in list"
        :key="row.id"
        :to="'/works/' + row.id"
      >
        <div class="thumbnail"><Landscape :id="row.id" /></div>
        <div>
          <span class="reason">{{ row.reason }}</span>
          <h3>{{ row.work.title }}</h3>
          <span class="muted">{{ row.work.game }} · {{ row.work.author }}</span>
        </div>
      </RouterLink>
    </div>
    <p v-else-if="!busy" class="muted">
      {{ workId ? "还没有相似作品。" : "暂时没有更多推荐。" }}
      <RouterLink to="/games">逛逛游戏广场</RouterLink>
    </p>
  </section>
</template>
