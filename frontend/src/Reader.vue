<script setup lang="ts">
import { ref, onMounted, nextTick, onUnmounted } from "vue";
import { api } from "./store";
import { readerPosition } from "./management";
import Danmaku from "./Danmaku.vue";
import { markDownload } from "./transfer";
import type { Story } from "./story";
import Landscape from "./Landscape.vue";
interface Compatibility {
  compatible: boolean;
  bridgeEnabled?: boolean;
  reason: string;
  lines: number;
  bytes: number;
  cursor: number;
  storyVersion: number;
}
interface Playback {
  title: string;
  version: number;
  cursor: number;
  turns: { speaker: string; text: string }[];
}
const props = defineProps<{
  workId: number;
  version: number;
  preview: Story;
}>();
defineEmits<{ download: [] }>();
const base = "api/works/" + props.workId;
const info = ref<Compatibility>(),
  story = ref<Playback>(),
  position = ref(0),
  dialog = ref<HTMLDialogElement>(),
  busy = ref(false),
  error = ref(""),
  manual = ref<HTMLDetailsElement>();
onMounted(async () => {
  try {
    info.value = await api<Compatibility>(
      base + "/compatibility?version=" + props.version,
    );
  } catch (e) {
    error.value = (e as Error).message;
  }
});
onUnmounted(() => dialog.value?.close());
const browser = ref(false);
async function preview(line = 0) {
  if (busy.value) return;
  browser.value = true;
  position.value = line;
  story.value = {
    title: props.preview.title,
    turns: props.preview.turns,
    version: props.version,
    cursor: line,
  };
  await nextTick();
  dialog.value?.showModal();
}
defineExpose({ preview });
async function open() {
  if (busy.value || !info.value?.compatible) return;
  busy.value = true;
  error.value = "";
  try {
    const response = await api<Playback>(base + "/client", {
      version: props.version,
    });
    if (!response.turns.length) throw Error("客户端未返回可读对白");
    position.value = readerPosition(response.cursor, response.turns.length);
    browser.value = false;
    story.value = response;
    await nextTick();
    dialog.value?.showModal();
  } catch (e) {
    error.value = (e as Error).message;
    if (manual.value) manual.value.open = true;
  } finally {
    busy.value = false;
  }
}
function step(amount: number) {
  if (story.value)
    position.value = readerPosition(
      position.value + amount,
      story.value.turns.length,
    );
}
</script>
<template>
  <section class="review integration">
    <div class="dash-head">
      <div>
        <h3>客户端只读回放 · v{{ version }}</h3>
        <div class="line" v-if="info">
          <span class="state" :class="{ pending: !info.compatible }">{{
            info.compatible ? "协议兼容" : "不兼容"
          }}</span>GWL v{{ info.storyVersion }} · {{ info.lines }} 条对白 ·
          {{ info.bytes.toLocaleString() }} 字节
        </div>
      </div>
      <button
        class="primary"
        v-if="info?.bridgeEnabled !== false"
        @click="open"
        :disabled="busy || !info?.compatible"
      >
        {{ busy ? "连接中…" : "调用本机客户端" }}
      </button>
    </div>
    <p v-if="info && !info.compatible">{{ info.reason }}</p>
    <p v-if="info?.bridgeEnabled === false" class="muted">
      容器版支持网页预览。要在本机回放，请下载剧情后用 GalWithoutLimit 打开。
    </p>
    <p v-else class="muted">
      兼容性检查不连接客户端。点击后仅把选中的剧情发送到本机
      GalWithoutLimit（127.0.0.1:4173），在此只读回放。无需原作，不写入存档。
    </p>
    <output v-if="error" role="alert">{{ error }}</output>
    <details ref="manual">
      <summary>手动下载与打开</summary>
      <p>
        下载 v{{ version }} 的 .gwl 文件，启动本机 GalWithoutLimit，在「随身剧情
        · GWL」中点击「打开 .gwl
        文件」，选中下载的文件后点击「只读回放」。客户端未启动时，也可直接阅读下方剧情预览。
      </p>
      <a
        class="secondary"
        :href="'/download/' + workId + '?version=' + version"
        download
        @click="
          markDownload($event);
          $emit('download');
        "
        >下载 v{{ version }} .gwl</a
      >
    </details>
  </section>
  <dialog
    ref="dialog"
    @close="story = undefined"
    class="player"
    aria-labelledby="reader-title"
    @keydown.left.prevent="step(-1)"
    @keydown.right.prevent="step(1)"
  >
    <template v-if="story"
      ><div class="reader-art"><Landscape :id="workId" /></div>
      <Danmaku :work-id="workId" :version="version" :line="position" />
      <div class="reading">
        <div class="dash-head">
          <h3 id="reader-title">{{ story.title }} · v{{ story.version }}</h3>
          <button class="secondary" @click="dialog?.close()">
            {{ browser ? "关闭预览" : "关闭回放" }}
          </button>
        </div>
        <p class="muted">
          {{ browser ? "网页预览" : "只读回放" }} · {{ position + 1 }} /
          {{ story.turns.length }}
        </p>
        <progress :value="position + 1" :max="story.turns.length" />
        <div class="utterance" aria-live="polite" :key="position">
          <b>{{ story.turns[position].speaker }}</b>
          <p>{{ story.turns[position].text }}</p>
        </div>
        <div class="dash-head">
          <button
            :disabled="position === 0"
            class="secondary"
            @click="step(-1)"
          >
            上一句
          </button>
          <button
            :disabled="position === story.turns.length - 1"
            class="primary"
            @click="step(1)"
          >
            下一句
          </button>
        </div>
      </div></template
    >
  </dialog>
</template>
