<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { api, useWorkshop } from "./store";
import { connectWorks, type Counts } from "./insights";
import Landscape from "./Landscape.vue";
type Row = Omit<Counts, "previews"> & { id: number; score: number };
const s = useWorkshop(),
  days = ref(7),
  game = ref(0),
  metric = ref<keyof typeof labels>("hot");
const labels = {
  hot: "热度",
  downloads: "下载",
  hearts: "点赞",
  stars: "收藏",
  comments: "评论",
};
const rows = ref<Row[]>([]),
  error = ref(""),
  busy = ref(false);
const list = computed(() => connectWorks(rows.value, s.items));
let seq = 0;
async function load() {
  const n = ++seq;
  busy.value = true;
  error.value = "";
  try {
    const r = await api<{ items: Row[] }>(
      "api/rankings?days=" +
        days.value +
        "&metric=" +
        metric.value +
        (game.value ? "&gameId=" + game.value : ""),
    );
    if (n === seq) rows.value = r.items;
  } catch (e) {
    if (n === seq) error.value = (e as Error).message;
  } finally {
    if (n === seq) busy.value = false;
  }
}
watch([days, metric, game], load, { immediate: true });
function reset() {
  days.value = 0;
  metric.value = "hot";
  game.value = 0;
}
</script>
<template>
  <div class="dashboard">
    <div class="dash-head">
      <h2>排行榜</h2>
      <div class="period">
        <button
          v-for="n in [1, 7, 30, 0]"
          :key="n"
          :aria-pressed="days === n"
          @click="days = n"
        >
          {{ n === 0 ? "总榜" : n === 1 ? "今日" : "近 " + n + " 天" }}
        </button>
      </div>
    </div>
    <section class="review board">
      <div class="dash-head">
        <div class="rank-tabs">
          <button
            v-for="(label, key) in labels"
            :key="key"
            :aria-pressed="key === metric"
            @click="metric = key"
          >
            {{ label }}榜
          </button>
        </div>
        <select aria-label="排行榜游戏" v-model="game">
          <option :value="0">全部游戏</option>
          <option v-for="g in s.games" :key="g.id" :value="g.id">
            {{ g.name }}
          </option>
        </select>
      </div>
      <p class="muted">
        {{
          metric === "hot"
            ? "热度 = 下载 + 点赞 × 2 + 收藏 × 3 + 评论 × 2"
            : "按所选时段的" + labels[metric] + "数排序"
        }}
        · 北京时间 · 最多展示 50 部
      </p>
      <p v-if="busy">正在读取榜单…</p>
      <div v-else-if="error" class="empty">
        {{ error }}<button @click="load">重试</button>
      </div>
      <RouterLink
        v-else-if="list.length"
        class="ranking"
        v-for="(row, i) in list"
        :key="row.id"
        :to="'/works/' + row.id"
      >
        <span class="position">{{ i + 1 }}</span>
        <div class="thumbnail"><Landscape :id="row.id" /></div>
        <div class="rank-info">
          <h3>{{ row.work.title }}</h3>
          <span class="muted">{{ row.work.game }} · {{ row.work.author }}</span>
          <div class="counts">
            <span>下载 {{ row.downloads }}</span
            ><span>点赞 {{ row.hearts }}</span
            ><span>收藏 {{ row.stars }}</span
            ><span>评论 {{ row.comments }}</span>
          </div>
        </div>
        <div class="points">
          <b>{{ row.score }}</b
          >{{ labels[metric] }}
        </div></RouterLink
      >
      <div class="vacant" v-else>
        <div class="empty-art"><Landscape :id="7" /></div>
        <h3>静候第一部上榜作品</h3>
        <p>
          当前范围暂无上榜作品。{{
            metric === "hot"
              ? "下载、点赞、收藏或评论后，作品就有机会登上热度榜。"
              : "试试更长的时间范围，或切换到其他榜单。"
          }}
        </p>
        <div class="actions">
          <button
            class="secondary"
            v-if="days || game || metric !== 'hot'"
            @click="reset"
          >
            查看全部游戏总榜</button
          ><RouterLink to="/" class="primary">发现作品</RouterLink>
        </div>
      </div>
    </section>
  </div>
</template>
