<script setup lang="ts">
import { computed, ref, onMounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, useWorkshop, type Work, type User } from "./store";
import Icon from "./Icon.vue";
import Landscape from "./Landscape.vue";
const emit = defineEmits<{ open: [name: string, item?: Work] }>();
const s = useWorkshop(),
  route = useRoute(),
  router = useRouter();
const tab = String(route.name),
  authorId = Number(route.params.id);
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
const query = ref(""),
  filter = ref(""),
  index = ref(0),
  sort = ref<"id" | "downloads" | "likes">("id");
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
        (tab === "author" && a.authorId !== authorId) ||
        (tab === "mine" && !a.mine) ||
        (tab === "favorites" && !a.starred)
      )
        return false;
      return (
        (!filter.value || a.mode === filter.value) &&
        [a.title, a.author, a.source.scene, a.source.summary].some((x) =>
          x.toLowerCase().includes(word),
        )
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
  <section v-if="tab === 'discover' && hero && !query" id="hero">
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
  <section v-if="tab === 'author'" class="profile">
    <template v-if="author"
      ><div class="portrait">{{ author.avatar }}</div>
      <div class="details">
        <h2>{{ author.nickname }}</h2>
        <p>{{ author.bio || "还没有填写个人简介。" }}</p>
      </div>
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
    <div id="tools">
      <h2>{{ heading }}</h2>
      <label
        ><Icon name="search" /><input
          v-model="query"
          type="search"
          placeholder="搜索作品、作者或场景"
          aria-label="搜索" /></label
      ><select v-model="sort" aria-label="排序" id="sort">
        <option value="id">最新发布</option>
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
        {{ label }}</button
      ><span>{{ list.length }} 部作品</span>
    </div>
    <div id="grid">
      <div
        v-for="a in list"
        :key="a.id"
        class="card"
        @click="emit('open', 'preview', a)"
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
            <Icon name="heart" />
          </button>
        </div>
        <div class="info">
          <h3>
            <button>{{ a.title }}</button>
          </h3>
          <p>{{ a.source.summary }}</p>
          <div class="line">
            <button class="author" @click.stop="visit(a)">
              <span class="avatar">{{ Array.from(a.author)[0] }}</span
              >{{ a.author }}</button
            ><span class="end" /><Icon name="heart" />{{ a.likes }}　<Icon
              name="down"
            />{{ a.downloads }}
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
  </template>
</template>
