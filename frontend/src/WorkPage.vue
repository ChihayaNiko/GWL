<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, useWorkshop, type Work } from "./store";
import { dateText } from "./community";
import type { Story } from "./story";
import Landscape from "./Landscape.vue";
import Discussion from "./Discussion.vue";
import Suggestions from "./Suggestions.vue";
import { markDownload } from "./transfer";
import Reader from "./Reader.vue";
import Subscriptions from "./Subscriptions.vue";
import Icon from "./Icon.vue";
interface Version {
  version: number;
  title: string;
  rights: string;
  note: string;
  createdAt: string;
}
const reader = ref<InstanceType<typeof Reader>>();
const emit = defineEmits<{ open: [name: string, item?: Work] }>();
const s = useWorkshop(),
  route = useRoute(),
  router = useRouter(),
  id = Number(route.params.id);
const work = computed(() => s.items.find((a) => a.id === id)),
  versions = ref<Version[]>([]),
  story = ref<Story>();
const error = ref(""),
  busy = ref(false),
  version = computed(() => Number(route.query.version) || work.value?.version);
const current = computed(() =>
  versions.value.find((v) => v.version === version.value),
);
let request = 0;
watch(
  () => work.value?.version,
  async (value) => {
    if (!value) return;
    try {
      versions.value = (
        await api<{ items: Version[] }>("api/works/" + id + "/versions")
      ).items;
    } catch (e) {
      s.toast((e as Error).message);
    }
  },
  { immediate: true },
);
watch(
  version,
  async (v) => {
    const n = ++request;
    story.value = undefined;
    error.value = "";
    if (!v) return;
    try {
      const result = await api<Story>("preview/" + id + "?version=" + v);
      if (n === request) story.value = result;
    } catch (e) {
      if (n === request) error.value = (e as Error).message;
    }
  },
  { immediate: true },
);
async function act(action: "like" | "star" | "withdraw") {
  if (!s.user) return emit("open", "login");
  if (action === "withdraw" && !confirm("确认撤回作品及全部历史版本？")) return;
  busy.value = true;
  try {
    if (action === "like") await api("api/works/" + id + "/like", {});
    else await api(action, { id });
    if (action === "withdraw") {
      s.toast("已撤回");
      await router.push("/mine");
    }
    await s.reload();
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    busy.value = false;
  }
}
async function share() {
  try {
    await navigator.clipboard.writeText(location.href);
    s.toast("已复制本机作品链接");
  } catch {
    window.prompt("复制本机作品链接", location.href);
  }
}
function count() {
  window.setTimeout(() => s.reload().catch((e) => s.toast(e.message)), 600);
}
</script>
<template>
  <div v-if="!work" class="empty">
    作品不存在或已下架。<RouterLink to="/">返回发现</RouterLink>
  </div>
  <template v-else>
    <div class="crumbs">
      <RouterLink to="/">发现</RouterLink> /
      <RouterLink :to="'/games/' + work.gameId">{{ work.game }}</RouterLink> /
      作品详情
    </div>
    <section class="feature">
      <div class="illustration"><Landscape :id="id" /></div>
      <div class="summary">
        <div class="line">
          <RouterLink v-if="work.authorId" :to="'/users/' + work.authorId">{{
            work.author
          }}</RouterLink><span v-else>{{ work.author }}</span> ·
          {{ (story?.mode || work.mode) === "side" ? "支线剧情" : "后日谈" }} ·
          v{{ version }} ·
          {{
            (current?.rights || work.rights) === "original"
              ? "原创声明"
              : "已获授权声明"
          }}
        </div>
        <h2>{{ story?.title || work.title }}</h2>
        <p>{{ story?.source.summary || work.source.summary }}</p>
        <div class="chips">
          <RouterLink
            v-for="tag in work.tags"
            :key="tag"
            :to="{ path: '/', query: { tag } }"
            >#{{ tag }}</RouterLink
          >
        </div>
        <div class="actions">
          <a
            v-if="story"
            class="primary"
            :href="'/download/' + id + '?version=' + version"
            download
            @click="
              markDownload($event);
              count();
            "
            ><Icon name="down" />下载 .gwl</a
          >
          <button
            class="secondary"
            :class="{ liked: work.liked }"
            :aria-pressed="work.liked"
            :disabled="busy"
            @click="act('like')"
          >
            <Icon name="heart" />{{ work.liked ? "取消点赞" : "点赞" }}
            {{ work.hearts }}
          </button>
          <button
            class="secondary"
            :aria-pressed="work.starred"
            :disabled="busy"
            @click="act('star')"
          >
            {{ work.starred ? "★ 取消收藏" : "☆ 收藏" }} {{ work.likes }}
          </button>
        </div>
        <Subscriptions
          v-if="!work.mine"
          :work-id="id"
          :version="version"
          @open="emit('open', $event)"
        />
        <div class="line links">
          {{ work.downloads }} 次下载<button @click="share">复制链接</button
          ><button @click="emit('open', 'report', work)">
            举报 / 版权申诉
          </button>
        </div>
      </div>
    </section>
    <Reader
      ref="reader"
      :preview="story"
      v-if="version && story"
      :key="version"
      :work-id="id"
      :version="version"
      @download="count"
    />
    <div class="columns">
      <div>
        <section class="review">
          <div class="dash-head">
            <h3>
              剧情预览
              <span class="muted" v-if="story"
                >· {{ story.turns.length }} 条对白</span
              >
            </h3>
            <button v-if="story" class="secondary" @click="reader?.preview()">
              逐句预览
            </button>
          </div>
          <template v-if="story"
            ><p class="muted">{{ story.source.scene }}</p>
            <div class="turns" :key="version">
              <button
                class="turn"
                v-for="(t, i) in story.turns"
                :key="i"
                @click="reader?.preview(i)"
                title="从本句预览"
              >
                <b>{{ t.speaker }}</b>{{ t.text }}
              </button>
            </div></template
          >
          <p v-else>{{ error || "正在读取剧情…" }}</p>
        </section>
        <Discussion :id="id" @open="emit('open', $event)" />
      </div>
      <aside>
        <section v-if="work.mine" class="review manage">
          <h3>作品管理</h3>
          <button class="primary" @click="emit('open', 'version', work)">
            上传新版本
          </button>
          <button class="secondary" @click="emit('open', 'edit', work)">
            编辑作品信息
          </button>
          <button :disabled="busy" @click="act('withdraw')">撤回作品</button>
        </section>
        <section class="review">
          <h3>版本历史</h3>
          <div v-for="v in versions" :key="v.version" class="revision">
            <div class="line">
              <b
                >v{{ v.version }}
                {{ v.version === work.version ? "· 最新" : "" }}</b
              ><time class="end">{{ dateText(v.createdAt) }}</time>
            </div>
            <h4>{{ v.title }}</h4>
            <p>{{ v.note || "暂无版本说明" }}</p>
            <div class="line">
              <RouterLink
                :to="{ path: route.path, query: { version: v.version } }"
                >{{
                  version === v.version ? "正在预览" : "预览此版"
                }}</RouterLink><a
                :href="'/download/' + id + '?version=' + v.version"
                download
                @click="
                  markDownload($event);
                  count();
                "
                >下载 v{{ v.version }}</a
              >
            </div>
          </div>
        </section>
      </aside>
    </div>
    <Suggestions :work-id="id" />
  </template>
</template>

<style scoped>
button.turn {
  display: block;
  text-align: left;
  width: 100%;
  font-weight: 400;
  overflow-wrap: anywhere;
}
button.turn:hover {
  background: #ece9ff;
}
</style>
