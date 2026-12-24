<script setup lang="ts">
import { computed, ref, onMounted, nextTick } from "vue";
import { api, useWorkshop } from "./store";
import { threads, dateText } from "./community";
interface Comment {
  id: number;
  userId: number;
  nickname: string;
  avatar: string;
  text: string;
  parentId: number | null;
  createdAt: string;
}
const props = defineProps<{ id: number }>(),
  emit = defineEmits<{ open: [name: string] }>();
const s = useWorkshop(),
  list = ref<Comment[]>([]),
  groups = computed(() => threads(list.value));
const text = ref(""),
  reply = ref<Comment>(),
  input = ref<HTMLTextAreaElement>(),
  busy = ref(false),
  error = ref("");
const path = "api/works/" + props.id + "/comments";
async function refresh() {
  error.value = "";
  try {
    list.value = (await api<{ items: Comment[] }>(path)).items;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
onMounted(refresh);
async function respond(c: Comment) {
  if (!s.user) return emit("open", "login");
  reply.value = c;
  await nextTick();
  input.value?.focus();
}
async function update(remove?: Comment) {
  if (!s.user) return emit("open", "login");
  if (busy.value || (!remove && !text.value.trim())) return;
  if (remove && !confirm("确认删除这条评论？")) return;
  busy.value = true;
  try {
    if (remove) await api("api/comments/" + remove.id + "/delete", {});
    else {
      await api(path, {
        text: text.value.trim(),
        parentId: reply.value?.id || 0,
      });
      text.value = "";
    }
    if (!remove || remove.id === reply.value?.id) reply.value = undefined;
    await refresh();
    await s.reload();
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="review discussion">
    <h3>评论 · {{ list.length }}</h3>
    <form v-if="s.user" @submit.prevent="update()">
      <div class="line" v-if="reply">
        回复 {{ reply.nickname
        }}<button type="button" @click="reply = undefined">取消回复</button>
      </div>
      <textarea
        ref="input"
        maxlength="500"
        rows="3"
        v-model="text"
        required
        :aria-label="reply ? '回复内容' : '评论内容'"
        placeholder="分享你的阅读感受…"
      ></textarea>
      <div class="line">
        <span>{{ text.length }} / 500</span
        ><button class="primary end" :disabled="busy || !text.trim()">
          {{ reply ? "提交回复" : "发表评论" }}
        </button>
      </div>
    </form>
    <button v-else class="secondary" @click="emit('open', 'login')">
      登录后评论
    </button>
    <output>{{ error }}</output>
    <div class="thread" v-for="group in groups" :key="group[0].id">
      <div v-for="c in group" :key="c.id" :class="{ reply: c.parentId }">
        <div class="line">
          <RouterLink :to="'/users/' + c.userId"
            >{{ c.avatar }} {{ c.nickname }}</RouterLink
          ><time class="end">{{ dateText(c.createdAt) }}</time>
        </div>
        <p>{{ c.text }}</p>
        <div class="line">
          <button v-if="!c.parentId" @click="respond(c)">回复</button
          ><button
            v-if="s.user?.id === c.userId || s.user?.role === 'ADMIN'"
            :disabled="busy"
            @click="update(c)"
          >
            删除
          </button>
        </div>
      </div>
    </div>
  </section>
</template>
