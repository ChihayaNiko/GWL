<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useWorkshop } from "./store";
import type { Work } from "./store";
import Icon from "./Icon.vue";
import Panels from "./Panels.vue";
const s = useWorkshop(),
  route = useRoute(),
  router = useRouter();
const panel = ref(""),
  work = ref<Work>(),
  ready = ref(false),
  error = ref("");
function open(name: string, item?: Work) {
  work.value = item;
  panel.value =
    !s.user &&
    ["edit", "version", "profile", "publish", "password", "report"].includes(
      name,
    )
      ? "login"
      : name;
}
watch(
  () => route.path,
  () => (panel.value = ""),
);
async function start() {
  error.value = "";
  try {
    await s.account("me");
    await s.reload();
    ready.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function refreshInbox() {
  if (s.user && document.visibilityState === "visible")
    s.inbox().catch(() => {});
}
let poll: number;
onMounted(() => {
  start();
  poll = window.setInterval(refreshInbox, 60000);
  window.addEventListener("focus", refreshInbox);
});
onUnmounted(() => {
  window.clearInterval(poll);
  window.removeEventListener("focus", refreshInbox);
});
</script>
<template>
  <header>
    <div class="wrap">
      <RouterLink to="/"
        ><strong><Icon name="logo" /> GWL <b>创意工坊</b></strong></RouterLink
      >
      <nav>
        <RouterLink to="/" active-class="on">发现</RouterLink>
        <RouterLink
          to="/games"
          :class="{ on: route.name === 'game' || route.name === 'games' }"
          >游戏广场</RouterLink
        >
        <RouterLink to="/rankings" active-class="on">排行榜</RouterLink>
        <RouterLink to="/studio" active-class="on">创作者中心</RouterLink>
        <button
          v-for="(label, path) in {
            favorites: '我的收藏',
            mine: '我的发布',
            following: '我的关注',
            notifications: '通知',
          }"
          :key="path"
          :class="{ on: route.name === path }"
          @click="s.user ? router.push('/' + path) : open('login')"
        >
          {{ label
          }}<span
            class="badge"
            v-if="path === 'notifications' && s.notices.some((n) => !n.seen)"
            >{{ s.notices.filter((n) => !n.seen).length }}</span
          >
        </button>
        <RouterLink
          v-if="s.user?.role === 'ADMIN'"
          to="/reports"
          active-class="on"
          >审核</RouterLink
        >
      </nav>
      <button id="add" class="primary" @click="open('publish')">
        <Icon name="plus" />发布作品
      </button>
      <button
        v-if="s.user"
        class="me"
        @click="router.push('/users/' + s.user.id)"
        aria-label="个人主页"
      >
        {{ s.user.avatar }} <span>{{ s.user.nickname }}</span>
      </button>
      <button v-else @click="open('login')">登录</button>
    </div>
  </header>
  <main class="wrap">
    <div class="empty" v-if="error">
      {{ error }} <button class="secondary" @click="start">重新连接</button>
    </div>
    <p v-else-if="!ready">正在读取本机工坊…</p>
    <RouterView v-else v-slot="{ Component }"
      ><component :is="Component" :key="route.path" @open="open"
    /></RouterView>
    <footer>
      GWL　·　仅分享原创或已获授权的纯文本剧情　　<button
        id="help"
        @click="open('help')"
      >
        格式与版权说明
      </button>
    </footer>
  </main>
  <Panels
    v-if="panel"
    :key="panel"
    :name="panel"
    :work="work"
    @close="panel = ''"
    @open="open"
  />
  <div id="toast" role="status">{{ s.message }}</div>
</template>
