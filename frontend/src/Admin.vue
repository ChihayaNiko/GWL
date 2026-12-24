<script setup lang="ts">
import { ref, computed, watch, nextTick } from "vue";
import DeadLetters from "./DeadLetters.vue";
import DanmakuActions from "./DanmakuActions.vue";
import type { Flagged } from "./danmaku";
import { api, useWorkshop } from "./store";
import { dateText } from "./community";
import { canReview, validReason, outcomes, type Report } from "./management";
defineEmits<{ open: [name: string] }>();
const s = useWorkshop();
const counts = {
  pending: "待处理举报",
  claims: "待处理版权",
  active: "在架作品",
  removed: "已下架",
  users: "用户总数",
  banned: "已封禁",
};
const tabs = {
  pending: "举报队列",
  danmaku: "弹幕举报",
  failures: "弹幕补偿",
  claims: "版权申诉",
  history: "处理记录",
  users: "用户管理",
  works: "作品管理",
  logs: "操作日志",
};
const actions = {
  remove: "下架作品",
  restore: "恢复上架",
  dismiss: "驳回举报",
  ban: "封禁用户",
  unban: "解除封禁",
};
const statuses = { active: "在架", removed: "已下架", withdrawn: "作者已撤回" };
interface Member {
  id: number;
  nickname: string;
  role: string;
  banned: boolean;
  reason: string;
}
interface Entry {
  id: number;
  title: string;
  author: string;
  rights: string;
  active: boolean;
  status: keyof typeof statuses;
  reason: string;
  version: number;
}
interface Log {
  id: number;
  actor: string;
  action: string;
  target: string;
  reason: string;
  createdAt: string;
}
interface Task {
  type: "reports" | "users" | "works";
  id: number;
  action: keyof typeof actions;
  title: string;
}
const overview = ref<Record<keyof typeof counts, number>>(),
  tab = ref<keyof typeof tabs>("pending");
const members = ref<Member[]>([]),
  works = ref<Entry[]>([]),
  reports = ref<Report[]>([]),
  logs = ref<Log[]>([]);
const query = ref(""),
  error = ref(""),
  busy = ref(false),
  saving = ref(false),
  task = ref<Task>(),
  reason = ref(""),
  dialog = ref<HTMLDialogElement>(),
  problem = ref("");
function matches(...fields: unknown[]) {
  return fields
    .join(" ")
    .toLowerCase()
    .includes(query.value.toLowerCase().trim());
}
const users = computed(() =>
  members.value.filter((m) =>
    matches(m.id, m.nickname, m.reason, m.banned ? "已封禁" : "正常"),
  ),
);
const library = computed(() =>
  works.value.filter((w) =>
    matches(w.title, w.id, w.author, w.reason, statuses[w.status]),
  ),
);
const queue = computed(() =>
  reports.value.filter(
    (r) =>
      canReview(r, tab.value) &&
      matches(r.title, r.id, r.reason, r.detail, r.reporter, r.decision),
  ),
);
const flags = ref<Flagged[]>([]);
const flagged = computed(() =>
  flags.value.filter((f) => matches(f.nickname, f.reason, f.text, f.user)),
);
const records = computed(() =>
  logs.value.filter((l) =>
    matches(l.actor, l.action, l.target, l.reason, actionName(l.action)),
  ),
);
const byId = computed(() => new Map(works.value.map((w) => [w.id, w])));
function actionName(name: string) {
  if (name === "dead-retry") return "重试弹幕补偿";
  if (name === "dead-discard") return "关闭弹幕补偿";
  return Object.hasOwn(actions, name)
    ? actions[name as keyof typeof actions]
    : name;
}
function rights(value?: string) {
  return value === "original"
    ? "原创声明"
    : value === "licensed"
      ? "已获授权声明"
      : "未记录版权声明";
}
async function list<T>(path: string) {
  return (await api<{ items: T[] }>("api/admin/" + path)).items;
}
async function load() {
  if (s.user?.role !== "ADMIN") return;
  busy.value = true;
  error.value = "";
  try {
    const [stats, u, w, r, l] = await Promise.all([
      api<Record<keyof typeof counts, number>>("api/admin/overview"),
      list<Member>("users"),
      list<Entry>("works"),
      list<Report>("reports"),
      list<Log>("logs"),
    ]);
    overview.value = stats;
    members.value = u;
    works.value = w;
    reports.value = r;
    logs.value = l;
    if (tab.value === "danmaku") flags.value = await list<Flagged>("danmaku");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
watch(() => s.user?.id, load, { immediate: true });
watch(tab, (value) => {
  query.value = "";
  if (value === "danmaku") load();
});
async function ask(
  type: Task["type"],
  id: number,
  action: Task["action"],
  title: string,
) {
  task.value = { type, id, action, title };
  reason.value = "";
  problem.value = "";
  await nextTick();
  dialog.value?.showModal();
}
async function submit() {
  const item = task.value;
  if (!item || saving.value || !validReason(reason.value)) return;
  saving.value = true;
  try {
    await api("api/admin/" + item.type + "/" + item.id, {
      action: item.action,
      reason: reason.value.trim(),
    });
    dialog.value?.close();
    s.toast("已完成" + actions[item.action]);
    await Promise.all([load(), s.reload().catch((e) => s.toast(e.message))]);
  } catch (e) {
    problem.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
</script>
<template>
  <div class="dashboard admin">
    <div class="dash-head">
      <h2>管理后台</h2>
      <button
        v-if="s.user?.role === 'ADMIN'"
        class="secondary"
        :disabled="busy"
        @click="load"
      >
        刷新数据
      </button>
    </div>
    <div v-if="s.user?.role !== 'ADMIN'" class="empty">
      仅管理员可访问。<button
        v-if="!s.user"
        class="primary"
        @click="$emit('open', 'login')"
      >
        登录
      </button>
    </div>
    <template v-else>
      <output v-if="error" role="alert">{{ error }}</output>
      <div v-if="overview" class="stats">
        <div v-for="(label, key) in counts" class="total" :key="key">
          <span>{{ label }}</span><b>{{ overview[key] }}</b>
        </div>
      </div>
      <div class="moderation">
        <div class="admin-tabs">
          <button
            v-for="(name, key) in tabs"
            :key="key"
            :aria-pressed="tab === key"
            @click="tab = key"
          >
            {{ name }}
          </button>
        </div>
        <div>
          <div class="dash-head">
            <h3>{{ tabs[tab] }}</h3>
            <input
              type="search"
              v-model="query"
              aria-label="筛选记录"
              placeholder="搜索当前列表"
            />
          </div>
          <p v-if="busy">正在读取…</p>
          <DeadLetters v-else-if="tab === 'failures'" :query="query" />
          <template v-else-if="tab === 'danmaku'">
            <section class="review case" v-for="item in flagged" :key="item.id">
              <b>{{ item.nickname }} · #{{ item.user }}</b>
              <p>{{ item.text }}</p>
              <p class="decision">举报理由　{{ item.reason }}</p>
              <DanmakuActions review :item="item" @done="load" />
            </section>
            <div v-if="!flagged.length && !error" class="empty">
              {{ query ? "暂无匹配记录。" : "当前队列已清空。" }}
            </div>
          </template>
          <template v-else-if="tab === 'users'">
            <section class="review case" v-for="m in users" :key="m.id">
              <div class="dash-head">
                <RouterLink :to="'/users/' + m.id"
                  >{{ m.nickname }} · #{{ m.id }}</RouterLink
                ><span class="state" :class="{ pending: m.banned }">{{
                  m.role === "ADMIN" ? "管理员" : m.banned ? "已封禁" : "正常"
                }}</span>
              </div>
              <p v-if="m.reason">最近操作理由　{{ m.reason }}</p>
              <button
                v-if="m.role !== 'ADMIN'"
                class="secondary"
                @click="
                  ask('users', m.id, m.banned ? 'unban' : 'ban', m.nickname)
                "
              >
                {{ m.banned ? "解除封禁" : "封禁用户" }}
              </button>
            </section>
            <div class="empty" v-if="!users.length">暂无匹配用户。</div>
          </template>
          <template v-else-if="tab === 'works'">
            <section class="review case" v-for="w in library" :key="w.id">
              <div class="dash-head">
                <h3>{{ w.title }}</h3>
                <span class="state">{{ statuses[w.status] }}</span>
              </div>
              <p class="muted">
                #{{ w.id }} · {{ w.author }} · v{{ w.version }} ·
                {{ rights(w.rights) }}
              </p>
              <p v-if="w.reason">最近操作理由　{{ w.reason }}</p>
              <div class="actions">
                <RouterLink v-if="w.active" :to="'/works/' + w.id"
                  >查看作品</RouterLink
                >
                <button
                  v-if="w.status !== 'withdrawn'"
                  class="secondary"
                  @click="
                    ask('works', w.id, w.active ? 'remove' : 'restore', w.title)
                  "
                >
                  {{ w.active ? "下架作品" : "恢复上架" }}
                </button>
                <span v-else class="muted">作者撤回的作品不可恢复。</span>
              </div>
            </section>
            <div class="empty" v-if="!library.length">暂无匹配作品。</div>
          </template>
          <template v-else-if="tab === 'logs'">
            <section class="review case" v-for="l in records" :key="l.id">
              <div class="dash-head">
                <b>{{ actionName(l.action) }} · {{ l.target }}</b
                ><time class="muted">{{ dateText(l.createdAt) }}</time>
              </div>
              <p>{{ l.reason }}</p>
              <span class="muted">操作人 {{ l.actor }} · #{{ l.id }}</span>
            </section>
            <div class="empty" v-if="!records.length">暂无匹配日志。</div>
          </template>
          <template v-else>
            <section class="review case" v-for="r in queue" :key="r.id">
              <div class="dash-head">
                <h3>{{ r.title }}</h3>
                <span
                  class="state"
                  :class="{ pending: r.status === 'pending' }"
                  >{{ outcomes[r.status] }}</span
                >
              </div>
              <p class="muted">
                #{{ r.id }} · {{ r.reporter }} ·
                {{ r.createdAt ? dateText(r.createdAt) : "历史记录" }}
              </p>
              <div class="decision">
                {{ byId.get(r.work)?.author }} ·
                {{ r.version ? "举报时 v" + r.version : "历史记录" }} ·
                {{ rights(r.rights) }}
              </div>
              <p>
                <b>{{ r.reason }}</b>　{{ r.detail }}
              </p>
              <p v-if="r.status !== 'pending'">
                处理理由　{{ r.decision || "未记录" }}
              </p>
              <div class="actions">
                <RouterLink
                  v-if="byId.get(r.work)?.active"
                  :to="{
                    path: '/works/' + r.work,
                    query: { version: r.version },
                  }"
                  >查看作品</RouterLink
                >
                <template v-if="r.status === 'pending'">
                  <button
                    class="secondary"
                    @click="ask('reports', r.id, 'dismiss', r.title)"
                  >
                    驳回举报
                  </button>
                  <button
                    class="primary"
                    @click="ask('reports', r.id, 'remove', r.title)"
                  >
                    {{
                      byId.get(r.work)?.active
                        ? "下架作品"
                        : "确认举报成立（作品已不可见）"
                    }}
                  </button>
                </template>
              </div>
            </section>
            <div class="empty" v-if="!queue.length">
              {{
                query
                  ? "暂无匹配记录。"
                  : tab === "history"
                    ? "暂无处理记录。"
                    : "当前队列已清空。"
              }}
            </div>
          </template>
        </div>
      </div>
      <dialog
        ref="dialog"
        aria-labelledby="decision-title"
        @cancel="saving && $event.preventDefault()"
      >
        <form v-if="task" @submit.prevent="submit">
          <h2 id="decision-title">确认{{ actions[task.action] }}</h2>
          <p>{{ task.title }} · #{{ task.id }}</p>
          <p class="muted" v-if="task.action === 'ban'">
            该用户的全部会话会立即失效。
          </p>
          <p class="muted" v-if="task.action === 'remove'">
            作品及其历史版本将停止展示和下载。
          </p>
          <p class="muted" v-if="task.type === 'reports'">
            举报人可以查看处理结果和理由。
          </p>
          <textarea
            rows="4"
            v-model="reason"
            required
            autofocus
            placeholder="填写处理理由（1–300 字）"
            aria-label="处理理由"
            :disabled="saving"
          />
          <div class="line">
            <span :class="{ invalid: [...reason.trim()].length > 300 }"
              >{{ [...reason.trim()].length }} / 300</span
            >
          </div>
          <output role="alert">{{ problem }}</output>
          <div class="actions">
            <button
              type="button"
              class="secondary"
              :disabled="saving"
              @click="dialog?.close()"
            >
              取消</button
            ><button class="primary" :disabled="saving || !validReason(reason)">
              确认{{ actions[task.action] }}
            </button>
          </div>
        </form>
      </dialog>
    </template>
  </div>
</template>
