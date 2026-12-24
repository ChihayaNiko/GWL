<script setup lang="ts">
import { watch, computed, ref, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, useWorkshop, type Work, type User } from "./store";
import Suggestions from "./Suggestions.vue";
import Icon from "./Icon.vue";
import Landscape from "./Landscape.vue";
const emit = defineEmits<{ open: [name: string, item?: Work] }>();
const s = useWorkshop(),
  route = useRoute(),
  router = useRouter();
const tab = String(route.name),
  authorId = Number(route.params.id);
const game = computed(() => s.games.find((g) => g.id === authorId));
const tag = ref(String(route.query.tag || ""));
watch(
  () => route.query.tag,
  (v) => (tag.value = String(v || "")),
);
const tagOptions = computed(() => [
  ...new Set(
    s.items
      .filter((a) => tab !== "game" || a.gameId === authorId)
      .flatMap((a) => a.tags),
  ),
]);
const social = ref<{
    following: boolean;
    followers: number;
    followingCount: number;
  }>(),
  busy = ref(false);
async function syncSocial(toggle = false) {
  if (tab !== "author") return;
  if (toggle && !s.user) return emit("open", "login");
  busy.value = true;
  try {
    if (toggle) await api("api/users/" + authorId + "/follow", {});
    social.value = await api("api/users/" + authorId + "/social");
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    busy.value = false;
  }
}
watch(
  () => s.user?.id,
  () => syncSocial(),
  { immediate: true },
);
const own = computed(() => authorId === s.user?.id);
const profile = ref<Omit<User, "email"> | null>(null),
  profileError = ref("");
const author = computed(() => (own.value ? s.user : profile.value));
onMounted(async () => {
  if (tab === "author" && !own.value) {
    try {
      profile.value = (
        await api<{ user: Omit<User, "email"> }>("api/users/" + authorId)
      ).user;
    } catch (e) {
      profileError.value = (e as Error).message;
    }
  }
});
const recommended = ref(false);
const query = ref(""),
  filter = ref(""),
  index = ref(0),
  sort = ref<"hearts" | "id" | "downloads" | "likes">("id");
const modes = { all: "全部", side: "支线剧情", after: "后日谈" };
const heading =
  tab === "mine"
    ? "我的发布"
    : tab === "favorites"
      ? "我的收藏"
      : tab === "author"
        ? "发布的作品"
        : "探索作品";
const featured = computed(() =>
  s.items.filter((a) => [7, 4, 3].includes(a.id)),
);
const hero = computed(() => featured.value[index.value] || featured.value[0]);
const list = computed(() => {
  const word = query.value.trim().toLowerCase();
  return s.items
    .filter((a) => {
      if (
        (tab === "game" && a.gameId !== authorId) ||
        (tag.value && !a.tags.includes(tag.value)) ||
        (tab === "author" && a.authorId !== authorId) ||
        (tab === "mine" && !a.mine) ||
        (tab === "favorites" && !a.starred)
      )
        return false;
      return (
        (!filter.value || a.mode === filter.value) &&
        [
          a.game,
          ...a.tags,
          a.title,
          a.author,
          a.source.scene,
          a.source.summary,
        ].some((x) => x.toLowerCase().includes(word))
      );
    })
    .sort((a, b) => b[sort.value] - a[sort.value]);
});
const pending = ref(new Set<number>());
async function star(a: Work) {
  if (!s.user) return emit("open", "login");
  pending.value.add(a.id);
  try {
    await api("star", { id: a.id });
    await s.reload();
    s.toast(a.starred ? "已取消收藏" : "已加入收藏");
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    pending.value.delete(a.id);
  }
}
function visit(a: Work) {
  if (a.authorId) router.push("/users/" + a.authorId);
  else query.value = a.author;
}
</script>
<template>
  <section
    v-if="tab === 'discover' && hero && !query && !tag && !filter"
    id="hero"
  >
    <Landscape :id="hero.id" />
    <article>
      <small>✦　编辑精选</small>
      <h1>{{ hero.title }}</h1>
      <p>{{ hero.source.summary }}</p>
      <button id="read" @click="emit('open', 'preview', hero)">
        预览剧情 <Icon name="arrow" />
      </button>
    </article>
    <div id="dots">
      <button
        v-for="(x, i) in featured"
        :key="x.id"
        :aria-label="x.title"
        :class="{ now: hero === x }"
        @click="index = i"
      />
    </div>
  </section>
  <section v-if="tab === 'game'" class="profile">
    <RouterLink to="/games" class="muted">游戏广场 /</RouterLink>
    <h2>{{ game?.name || "未找到该游戏" }}</h2>
  </section>
  <section v-if="tab === 'author'" class="profile">
    <template v-if="author"
      ><div class="portrait">{{ author.avatar }}</div>
      <div class="details">
        <h2>{{ author.nickname }}</h2>
        <span v-if="social" class="muted"
          >关注 {{ social.followingCount }}　粉丝 {{ social.followers }}</span
        >
        <p>{{ author.bio || "还没有填写个人简介。" }}</p>
      </div>
      <button
        v-if="social && !own"
        :disabled="busy"
        :class="social.following ? 'secondary' : 'primary'"
        @click="syncSocial(true)"
      >
        {{ social.following ? "取消关注" : "关注作者" }}
      </button>
      <div v-if="own" class="actions">
        <button class="secondary" @click="emit('open', 'profile')">
          编辑资料</button
        ><button @click="emit('open', 'password')">修改密码</button
        ><button @click="emit('open', 'logout')">退出登录</button>
      </div></template
    >
    <template v-else>{{ profileError || "正在读取作者资料…" }}</template>
  </section>
  <div v-if="!s.user && ['favorites', 'mine'].includes(tab)" class="empty">
    登录后查看{{ heading
    }}<button class="primary" @click="emit('open', 'login')">登录</button>
  </div>
  <template v-else>
    <div class="discover-tabs" v-if="tab === 'discover'">
      <button :aria-pressed="!recommended" @click="recommended = false">
        探索作品</button
      ><button :aria-pressed="recommended" @click="recommended = true">
        ✦ 为你推荐
      </button>
    </div>
    <Suggestions v-if="recommended" />
    <template v-else>
      <div id="tools">
        <h2 v-if="tab !== 'discover'">{{ heading }}</h2>
        <RouterLink v-if="tab === 'mine'" to="/studio">创作者中心 →</RouterLink>
        <label
          ><Icon name="search" /><input
            v-model="query"
            type="search"
            placeholder="搜索作品、作者或场景"
            aria-label="搜索" /></label
        ><select v-model="sort" aria-label="排序" id="sort">
          <option value="id">最新发布</option>
          <option value="hearts">最多点赞</option>
          <option value="likes">最多收藏</option>
          <option value="downloads">最多下载</option>
        </select>
      </div>
      <div id="filters">
        <button
          v-for="(label, key) in modes"
          :key="key"
          :class="{ active: (filter || 'all') === key }"
          @click="filter = key === 'all' ? '' : key"
        >
          {{ label }}</button><select v-model="tag" aria-label="标签筛选">
          <option value="">全部标签</option>
          <option v-for="t in tagOptions" :key="t" :value="t">
            {{ t }}
          </option></select
        ><span>{{ list.length }} 部作品</span>
      </div>
      <div id="grid">
        <div
          v-for="a in list"
          :key="a.id"
          class="card"
          @click="router.push('/works/' + a.id)"
        >
          <div class="cover">
            <Landscape :id="a.id" /><span class="tag">{{ modes[a.mode] }}</span
            ><button
              class="heart"
              :class="{ liked: a.starred }"
              :aria-label="a.starred ? '取消收藏' : '收藏'"
              :aria-pressed="!!a.starred"
              :disabled="pending.has(a.id)"
              @click.stop="star(a)"
            >
              <Icon name="star" />
            </button>
          </div>
          <div class="info">
            <h3>
              <RouterLink @click.stop :to="'/works/' + a.id">{{
                a.title
              }}</RouterLink>
            </h3>
            <div class="card-meta">
              <RouterLink @click.stop :to="'/games/' + a.gameId">{{
                a.game
              }}</RouterLink><span>v{{ a.version }}</span>
            </div>
            <p>{{ a.source.summary }}</p>
            <div class="chips" v-if="a.tags.length">
              <button
                v-for="t in a.tags"
                :key="t"
                @click.stop="tag = tag === t ? '' : t"
              >
                #{{ t }}
              </button>
            </div>
            <div class="line">
              <button class="author" @click.stop="visit(a)">
                <span class="avatar">{{ Array.from(a.author)[0] }}</span>{{
                  a.author
                }}</button
              ><span class="end" /><span class="metric" title="点赞"
                ><Icon name="heart" />{{ a.hearts }}</span
              >
              <span class="metric" title="评论"
                ><Icon name="comment" />{{ a.commentCount }}</span
              >
              <span class="metric" title="收藏"
                ><Icon name="star" />{{ a.likes }}</span
              >
              <span class="metric" title="下载"
                ><Icon name="down" />{{ a.downloads }}</span
              >
            </div>
          </div>
        </div>
      </div>
      <div v-if="!list.length" class="empty">
        暂无作品，试试其他筛选条件。<button
          v-if="tab === 'mine'"
          class="primary"
          @click="emit('open', 'publish')"
        >
          发布作品
        </button>
      </div>
    </template></template
  >
</template>
