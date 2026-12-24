<script setup lang="ts">
import { watch, ref } from "vue";
import { useRoute } from "vue-router";
import { api, useWorkshop, type User } from "./store";
import { dateText } from "./community";
defineEmits<{ open: [name: string] }>();
const s = useWorkshop(),
  following = useRoute().name === "following",
  busy = ref(false),
  error = ref("");
const people = ref<Pick<User, "id" | "nickname" | "avatar">[]>([]);
watch(
  () => s.user?.id,
  async (id) => {
    if (!id) return;
    busy.value = true;
    try {
      if (following)
        people.value = (
          await api<{ items: typeof people.value }>("api/following")
        ).items;
      else await s.inbox();
    } catch (e) {
      error.value = (e as Error).message;
    } finally {
      busy.value = false;
    }
  },
  { immediate: true },
);
async function read() {
  busy.value = true;
  try {
    await api("api/notifications/read", {});
    await s.inbox();
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div id="tools">
    <h2>{{ following ? "我的关注" : "通知" }}</h2>
    <button
      v-if="!following && s.user"
      :disabled="busy || !s.notices.some((n) => !n.seen)"
      class="secondary end"
      @click="read"
    >
      全部已读
    </button>
  </div>
  <div v-if="!s.user" class="empty">
    <button class="primary" @click="$emit('open', 'login')">登录后查看</button>
  </div>
  <p v-else-if="error">{{ error }}</p>
  <template v-else-if="following"
    ><RouterLink
      class="profile person"
      v-for="p in people"
      :key="p.id"
      :to="'/users/' + p.id"
      ><div class="portrait">{{ p.avatar }}</div>
      <h3>{{ p.nickname }}</h3>
      <span class="muted end">作者主页 →</span></RouterLink
    >
    <p v-if="!busy && !people.length" class="empty">
      还没有关注作者。进入作品的作者主页即可关注。
    </p></template
  >
  <template v-else>
    <RouterLink
      v-for="n in s.notices"
      :key="n.id"
      :class="['review', 'notice', { unread: !n.seen }]"
      :to="n.workId ? '/works/' + n.workId : '/users/' + n.actorId"
      ><span>{{ n.text }}</span
      ><time class="muted end">{{ dateText(n.createdAt) }}</time></RouterLink
    >
    <p v-if="!busy && !s.notices.length" class="empty">还没有收到通知。</p>
  </template>
</template>
