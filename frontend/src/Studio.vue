<script setup lang="ts">
import { ref, computed, watch } from "vue";
import { api, useWorkshop, type Work } from "./store";
import { metrics, series, type Metric, type StudioData } from "./insights";
import Icon from "./Icon.vue";
import Landscape from "./Landscape.vue";
const emit = defineEmits<{ open: [name: string, item?: Work] }>();
const s = useWorkshop(),
  days = ref(7),
  workId = ref(0),
  metric = ref<Metric>("previews"),
  data = ref<StudioData>(),
  error = ref(""),
  busy = ref(false),
  index = ref(0);
const daily = computed(() => data.value?.daily || []),
  selected = computed(() => daily.value[index.value]),
  chart = computed(() => series(daily.value, metric.value));
let seq = 0;
async function load() {
  const n = ++seq;
  error.value = "";
  if (!s.user) {
    data.value = undefined;
    return;
  }
  busy.value = true;
  try {
    const result = await api<StudioData>(
      "api/studio?days=" +
        days.value +
        (workId.value ? "&workId=" + workId.value : ""),
    );
    if (seq !== n) return;
    data.value = result;
    index.value = result.daily.length - 1;
  } catch (e) {
    if (seq === n) error.value = (e as Error).message;
  } finally {
    if (seq === n) busy.value = false;
  }
}
watch([days, workId, () => s.user?.id, () => s.items], load, {
  immediate: true,
});
function manage(name: string, id: number) {
  const item = s.items.find((w) => w.id === id && w.mine);
  if (item) emit("open", name, item);
  else s.reload().catch((e) => s.toast(e.message));
}
function inspect(id: number) {
  workId.value = id;
  window.scrollTo({ top: 0 });
}
</script>
<template>
  <div class="dashboard">
    <div class="dash-head">
      <div>
        <h2>创作者中心</h2>
        <span class="muted">在架作品的累计数据与每日变化</span>
      </div>
      <button v-if="s.user" class="secondary" :disabled="busy" @click="load">
        刷新数据
      </button>
    </div>
    <div v-if="!s.user" class="empty">
      登录后查看自己的作品数据<button
        class="primary"
        @click="emit('open', 'login')"
      >
        登录
      </button>
    </div>
    <div v-else-if="error" class="empty">
      {{ error
      }}<button class="secondary" @click="workId ? (workId = 0) : load()">
        重新查看
      </button>
    </div>
    <template v-else-if="data">
      <div v-if="!data.items.length" class="empty">
        你还没有在架作品。发布首部剧情后，即可查看预览、下载和互动趋势。<button
          class="primary"
          @click="emit('open', 'publish')"
        >
          发布作品
        </button>
      </div>
      <template v-else>
        <div class="dash-head">
          <h3>累计概览</h3>
          <select v-model="workId" aria-label="统计作品">
            <option :value="0">全部作品（{{ data.items.length }}）</option>
            <option v-for="w in data.items" :key="w.id" :value="w.id">
              {{ w.title }}
            </option>
          </select>
        </div>
        <div class="stats" :aria-busy="busy">
          <div class="total">
            <span>在架作品</span><b>{{ data.totals.works }}</b>
          </div>
          <div class="total">
            <span>作者粉丝</span><b>{{ data.totals.followers }}</b>
          </div>
          <button
            v-for="(label, key) in metrics"
            :key="key"
            :aria-pressed="metric === key"
            @click="metric = key"
            class="total"
          >
            <span>{{ label }}</span
            ><b>{{ data.totals[key] }}</b>
          </button>
        </div>
        <section class="review trend" :aria-busy="busy">
          <div class="dash-head">
            <h3>每日趋势</h3>
            <div class="period">
              <button
                v-for="n in [7, 30, 90]"
                :key="n"
                :aria-pressed="days === n"
                @click="days = n"
              >
                近 {{ n }} 天
              </button>
            </div>
          </div>
          <div class="trend-controls">
            <select aria-label="趋势指标" v-model="metric">
              <option v-for="(label, key) in metrics" :key="key" :value="key">
                {{ label }}
              </option>
            </select>
            <span
              >区间合计 <b>{{ chart.total }}</b>　单日最高
              <b>{{ chart.peak }}</b></span
            >
            <output v-if="selected" class="end"
              >{{ selected.date }}　{{ metrics[metric] }}
              {{ selected[metric] }}</output
            >
          </div>
          <div class="plot" v-if="daily.length">
            <div
              v-for="(row, i) in daily"
              :key="row.date"
              :class="{ highlight: i === index }"
              @pointerenter="index = i"
              @click="index = i"
              :title="row.date + ' · ' + metrics[metric] + ' ' + row[metric]"
            >
              <span v-if="chart.heights[i] > 0" :style="{ height: chart.heights[i] + '%' }" />
            </div>
          </div>
          <div class="timeline" v-if="daily.length">
            <span>{{ daily[0].date.slice(5) }}</span
            ><input
              type="range"
              aria-label="查看每日数据"
              :aria-valuetext="selected?.date"
              v-model.number="index"
              min="0"
              :max="daily.length - 1"
            /><span>{{ daily[daily.length - 1].date.slice(5) }}</span>
          </div>
          <details class="muted">
            <summary>统计说明 · 北京时间，含今天</summary>
            <p>
              预览自 V0.6
              起按成功请求计数，下载包含旧版本，两者均含作者本人。每日点赞、收藏和评论按新增且仍保留的记录统计。升级前日期不明的记录只计入累计。作者粉丝为当前总数。
            </p>
          </details>
        </section>
        <section class="review catalog">
          <div class="dash-head">
            <h3>作品管理</h3>
            <RouterLink to="/mine">我的发布 <Icon name="arrow" /></RouterLink>
          </div>
          <div class="catalog-row" v-for="w in data.items" :key="w.id">
            <RouterLink class="mini-title" :to="'/works/' + w.id"
              ><div class="thumbnail"><Landscape :id="w.id" /></div>
              <div>
                <b>{{ w.title }}</b>
                <div class="muted">{{ w.game }} · v{{ w.version }}</div>
              </div></RouterLink
            >
            <div class="counts">
              <span v-for="(label, key) in metrics" :key="key"
                >{{ label }} {{ w[key] }}</span
              >
            </div>
            <div class="actions">
              <button @click="inspect(w.id)">趋势</button
              ><button @click="manage('edit', w.id)">编辑信息</button
              ><button @click="manage('version', w.id)">上传新版本</button>
            </div>
          </div>
        </section>
      </template>
    </template>
    <p v-else>正在读取创作数据…</p>
  </div>
</template>
