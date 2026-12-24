<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { api, useWorkshop } from "./store";
import { canReadVersion, type Subscription } from "./management";
import Landscape from "./Landscape.vue";
const props = defineProps<{ workId?: number; version?: number }>(),
  emit = defineEmits<{ open: [name: string] }>();
const s = useWorkshop(),
  items = ref<Subscription[]>([]),
  busy = ref(false),
  error = ref(""),
  onlyNew = ref(false);
const current = computed(() => items.value.find((i) => i.id === props.workId));
const updates = computed(() =>
  items.value.filter((x) => x.updated && x.active),
);
const visible = computed(() => (onlyNew.value ? updates.value : items.value));
let seq = 0;
async function load() {
  const n = ++seq;
  error.value = "";
  if (!s.user) {
    items.value = [];
    busy.value = false;
    return;
  }
  busy.value = true;
  try {
    const result = await api<{ items: Subscription[] }>("api/subscriptions");
    if (n === seq) items.value = result.items;
  } catch (e) {
    if (n === seq) error.value = (e as Error).message;
  } finally {
    if (n === seq) busy.value = false;
  }
}
watch(() => s.user?.id, load, { immediate: true });
async function act(
  id: number,
  action: "read" | "subscribe" | "unsubscribe",
  version?: number,
) {
  if (!s.user) return emit("open", "login");
  if (busy.value) return;
  busy.value = true;
  try {
    await api(
      "api/works/" + id + "/subscription",
      action === "read" ? { action, version } : { action },
    );
    s.toast(
      action === "read"
        ? "已读至 v" + version
        : action === "subscribe"
          ? "已订阅作品更新"
          : "已取消订阅",
    );
    await load();
  } catch (e) {
    s.toast((e as Error).message);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div v-if="workId" class="actions subscribe">
    <template v-if="error"
      ><output>{{ error }}</output
      ><button @click="load">重试</button></template
    >
    <template v-else
      ><button
        :disabled="busy"
        :aria-pressed="!!current"
        @click="act(workId, current ? 'unsubscribe' : 'subscribe')"
      >
        {{ current ? "取消订阅" : "订阅更新" }}
      </button>
      <button
        v-if="current && version && canReadVersion(current, version)"
        :disabled="busy"
        @click="act(workId, 'read', version)"
      >
        标记已读至 v{{ version }}
      </button>
      <RouterLink v-else-if="current" to="/subscriptions"
        >已读至 v{{ current.seenVersion }} · 我的订阅</RouterLink
      >
      <span v-else class="muted">新版发布时接收站内通知</span></template
    >
  </div>
  <div v-else class="dashboard">
    <div class="dash-head">
      <h2>我的订阅</h2>
      <div v-if="s.user" class="period">
        <button :aria-pressed="!onlyNew" @click="onlyNew = false">
          全部 {{ items.length }}</button
        ><button :aria-pressed="onlyNew" @click="onlyNew = true">
          有更新 {{ updates.length }}
        </button>
      </div>
    </div>
    <div v-if="!s.user" class="empty">
      登录后查看作品更新<button class="primary" @click="emit('open', 'login')">
        登录
      </button>
    </div>
    <div v-else-if="error" class="empty">
      {{ error }}<button @click="load">重试</button>
    </div>
    <p v-else-if="busy && !items.length">正在读取订阅…</p>
    <div v-else-if="!visible.length" class="empty">
      {{
        onlyNew
          ? "所有更新都已读完。"
          : "在作品详情中订阅，作者发布新版时就能收到通知。"
      }}<RouterLink to="/">发现作品 →</RouterLink>
    </div>
    <section
      v-else
      v-for="item in visible"
      :key="item.id"
      class="review dash-head case"
    >
      <RouterLink
        v-if="item.active"
        class="mini-title"
        :to="'/works/' + item.id"
        ><div class="thumbnail"><Landscape :id="item.id" /></div>
        <div>
          <b>{{ item.title }}</b>
          <div class="muted">{{ item.game }} · {{ item.author }}</div>
        </div></RouterLink
      >
      <span v-else>{{ item.title }} · 已不可用</span>
      <span v-if="item.active" class="state" :class="{ pending: item.updated }"
        >{{ item.updated ? "新版 v" + item.version + " · " : "" }}已读至 v{{
          item.seenVersion
        }}</span
      >
      <div class="actions">
        <button
          v-if="item.active && item.updated"
          class="secondary"
          :disabled="busy"
          @click="act(item.id, 'read', item.version)"
        >
          标记已读</button
        ><button :disabled="busy" @click="act(item.id, 'unsubscribe')">
          取消订阅
        </button>
      </div>
    </section>
  </div>
</template>
