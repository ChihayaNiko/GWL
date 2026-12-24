<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { api, useWorkshop, type Work } from "./store";
import { readStoryFile, inspect, type Story } from "./story";
import { tagsText } from "./community";
import { submissionKey, markDownload } from "./transfer";
import Icon from "./Icon.vue";
const props = defineProps<{ name: string; work?: Work }>();
const emit = defineEmits<{ close: []; open: [name: string, item?: Work] }>();
const router = useRouter(),
  s = useWorkshop(),
  dialog = ref<HTMLDialogElement>(),
  error = ref(""),
  busy = ref(false);
const story = ref<Story>(),
  raw = ref(""),
  rights = ref(""),
  reason = ref("版权侵权"),
  detail = ref("");
const nickname = ref(s.user?.nickname || ""),
  email = ref(""),
  password = ref(""),
  current = ref(""),
  bio = ref(s.user?.bio || ""),
  avatar = ref(s.user?.avatar || "🌙");
const game = ref(props.work?.game || ""),
  tags = ref(props.work?.tags.join(",") || ""),
  note = ref("");
const labels: Record<string, string> = {
  profile: "编辑资料",
  password: "修改密码",
  logout: "退出登录",
  login: "登录",
  register: "注册",
  publish: "发布作品",
  edit: "编辑作品信息",
  version: "上传新版本",
  help: "格式与版权说明",
  report: "举报作品",
};
onMounted(async () => {
  dialog.value!.showModal();
  if (props.name === "preview") {
    try {
      story.value = await api<Story>("preview/" + props.work!.id);
    } catch (e) {
      error.value = (e as Error).message;
    }
  }
});
async function choose(event: Event) {
  const input = event.target as HTMLInputElement,
    f = input.files?.[0];
  raw.value = "";
  story.value = undefined;
  error.value = "";
  if (!f) return;
  try {
    const text = await readStoryFile(f);
    if (f !== input.files?.[0]) return;
    story.value = inspect(text);
    raw.value = text;
  } catch (e) {
    error.value =
      e instanceof SyntaxError
        ? "文件不是有效 JSON"
        : e instanceof TypeError
          ? "请使用 UTF-8 编码"
          : (e as Error).message;
  }
}
const keyFor = submissionKey();
function upload(path: string, data: object) {
  return api(path, data, keyFor(data));
}
async function submit(action: string) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    const id = props.work?.id;
    switch (action) {
      case "login":
        await s.account(action, {
          email: email.value,
          password: password.value,
        });
        break;
      case "register":
        await s.account(action, {
          email: email.value,
          password: password.value,
          nickname: nickname.value,
        });
        break;
      case "profile":
        await s.account(action, {
          nickname: nickname.value,
          avatar: avatar.value,
          bio: bio.value,
        });
        break;
      case "password":
        await s.account(action, {
          currentPassword: current.value,
          newPassword: password.value,
        });
        break;
      case "logout":
        await s.account(action, {});
        s.items = [];
        break;
      case "publish":
        if (!raw.value || !rights.value) return;
        await upload(action, {
          file: raw.value,
          rights: rights.value,
          game: game.value,
          tags: tagsText(tags.value),
          note: note.value,
        });
        break;
      case "edit":
        await api("api/works/" + id + "/edit", {
          game: game.value,
          tags: tagsText(tags.value),
        });
        break;
      case "version":
        if (!raw.value || !rights.value || !note.value)
          throw Error("请选择文件并填写版本说明及权利声明");
        await upload("api/works/" + id + "/versions", {
          file: raw.value,
          rights: rights.value,
          note: note.value,
        });
        break;
      case "report":
        await api(action, { id, reason: reason.value, detail: detail.value });
        break;
      case "withdraw":
        if (!confirm("撤回后将停止展示和下载，确认撤回？")) return;
        await api(action, { id });
        break;
      default:
        return;
    }
    emit("close");
    s.toast(
      action === "report"
        ? "已提交本地审核"
        : action === "withdraw"
          ? "已撤回"
          : action === "publish"
            ? "发布成功"
            : labels[action] + "成功",
    );
    if (action === "logout") await router.push("/");
    if (action === "publish") await router.push("/mine");
    await s.reload().catch((e) => s.toast(e.message));
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function download(event: Event) {
  markDownload(event);
  window.setTimeout(() => s.reload().catch((e) => s.toast(e.message)), 600);
}
</script>
<template>
  <dialog
    ref="dialog"
    aria-labelledby="panel-title"
    @cancel.prevent="!busy && emit('close')"
  >
    <button
      id="close"
      aria-label="关闭"
      :disabled="busy"
      @click="emit('close')"
    >
      ×
    </button>
    <h2 id="panel-title">{{ labels[name] || work?.title }}</h2>
    <template v-if="name === 'help'">
      <p>
        下载示例即可查看 .gwl v1 的 UTF-8 JSON 格式。仅接收 story，mode 为 side
        或 after。source 包含 scene 和 summary，每个 turn 包含 speaker 和
        text，cursor 从 0 开始。禁止私人存档、脚本、原作文件和素材。
      </p>
      <p>
        仅可分享原创或有授权的文本。署名和授权为发布者自述。请在预览页举报侵权，由本机管理员审核。撤回后无法追回已下载副本。
      </p>
      <p>
        本站不读取游戏目录。收藏和发布记录与账号关联。首次注册前请保留原浏览器
        Cookie，用于认领旧记录。
      </p>
    </template>
    <template v-else-if="name === 'preview' && work">
      <template v-if="story">
        <div class="line">
          <RouterLink
            v-if="work.authorId"
            :to="'/users/' + work.authorId"
            @click="emit('close')"
            >{{ work.author }}</RouterLink><span v-else>{{ work.author }}</span>
          · {{ work.mode === "side" ? "支线剧情" : "后日谈" }} ·
          {{ work.size }} 条对白 ·
          {{ work.rights === "original" ? "原创声明" : "已获授权声明" }}
        </div>
        <b>{{ story.source.scene }}</b>
        <p>{{ story.source.summary }}</p>
        <div class="line">
          <a
            class="primary"
            :href="'/download/' + work.id"
            download
            @click="download"
            ><Icon name="down" />下载 .gwl</a
          ><button class="secondary" @click="emit('open', 'report', work)">
            举报 / 版权申诉</button
          ><button
            v-if="work.mine"
            :disabled="busy"
            @click="submit('withdraw')"
          >
            撤回
          </button>
        </div>
        <h3>剧情预览</h3>
        <div v-for="(t, i) in story.turns" :key="i" class="turn">
          <b>{{ t.speaker }}</b>{{ t.text }}
        </div>
      </template>
      <p v-else-if="!error">正在读取剧情…</p>
    </template>
    <form v-else @submit.prevent="submit(name)">
      <fieldset :disabled="busy">
        <template v-if="name === 'publish' || name === 'edit'">
          <input
            required
            list="game-options"
            placeholder="选择或输入游戏名"
            maxlength="60"
            aria-label="游戏名称"
            v-model.trim="game"
          />
          <datalist id="game-options">
            <option v-for="g in s.games" :key="g.id" :value="g.name" />
          </datalist>
          <input
            placeholder="标签（逗号分隔，最多 6 个）"
            aria-label="标签"
            v-model="tags"
          />
        </template>
        <template v-if="name === 'publish' || name === 'version'">
          <textarea
            maxlength="300"
            :required="name === 'version'"
            v-model.trim="note"
            aria-label="版本说明"
            :placeholder="
              name === 'version' ? '版本说明（必填）' : '首版说明（选填）'
            "
          />
          <p>
            以「{{ s.user?.nickname }}」署名。仅接收无素材的 .gwl v1 剧情。JSON
            最大 1 MiB，gzip 文件最大 4 MiB，解压后也须符合 JSON
            上限。选择后仅在浏览器读取，确认发布时才提交至本机工坊。
          </p>
          <input
            required
            type="file"
            accept=".gwl"
            aria-label="选择剧情文件"
            @change="choose"
          />
          <div id="hint" v-if="story">
            {{ story.title }} · {{ story.turns.length }} 条对白
            <p>{{ story.source.summary }}</p>
          </div>
          <select required aria-label="权利声明" v-model="rights">
            <option value="">请选择版权声明</option>
            <option value="original">本人原创并同意分享</option>
            <option value="licensed">已获得权利人分享授权</option>
          </select>
        </template>
        <template v-if="name === 'report'">
          <p>{{ work?.title }} · 当前版本 v{{ work?.version }}</p>
          <p class="muted">
            如涉及历史版本，请在说明中注明版本号。提交后可在「我的举报」查看进度。
          </p>
          <select aria-label="举报原因" v-model="reason">
            <option>版权侵权</option>
            <option>违规内容</option>
            <option>其他</option></select
          ><textarea
            required
            maxlength="500"
            v-model.trim="detail"
            placeholder="说明问题、权属及作品出处，请勿填写隐私信息"
          ></textarea>
        </template>
        <template v-if="name === 'profile'">
          <p>{{ s.user?.email }} · 仅自己可见</p>
          <div class="avatars">
            <button
              type="button"
              v-for="a in ['🌙', '⭐', '🌊', '🌸', '🍃', '☀️']"
              :key="a"
              :aria-pressed="avatar === a"
              :class="{ active: avatar === a }"
              @click="avatar = a"
            >
              {{ a }}
            </button>
          </div>
        </template>
        <p v-if="name === 'register' || name === 'login'" class="muted">
          注册将认领此浏览器原有的游客作品与收藏。直接登录不会认领。请使用测试邮箱和独立密码。
        </p>
        <input
          v-if="name === 'login' || name === 'register'"
          required
          type="email"
          autocomplete="username"
          v-model.trim="email"
          placeholder="邮箱"
          aria-label="邮箱"
        />
        <input
          v-if="name === 'register' || name === 'profile'"
          required
          maxlength="24"
          v-model.trim="nickname"
          placeholder="昵称"
          aria-label="昵称"
        />
        <textarea
          v-if="name === 'profile'"
          maxlength="240"
          rows="4"
          v-model.trim="bio"
          placeholder="个人简介（公开，最多 240 字）"
          aria-label="个人简介"
        />
        <input
          v-if="name === 'password'"
          required
          type="password"
          autocomplete="current-password"
          v-model="current"
          placeholder="当前密码"
          aria-label="当前密码"
        />
        <input
          v-if="['login', 'register', 'password'].includes(name)"
          required
          type="password"
          :autocomplete="name === 'login' ? 'current-password' : 'new-password'"
          v-model="password"
          :placeholder="name === 'password' ? '新密码' : '密码'"
          :aria-label="name === 'password' ? '新密码' : '密码'"
        />
        <p v-if="name === 'password' || name === 'register'" class="muted">
          密码至少 10 个字符，最多 72 个 UTF-8 字节。
        </p>
        <p v-if="name === 'logout'">确认退出 {{ s.user?.nickname }} 的账号？</p>
        <div class="actions">
          <button
            class="primary"
            :disabled="(name === 'publish' || name === 'version') && !raw"
          >
            {{
              name === "edit"
                ? "保存修改"
                : name === "publish"
                  ? "确认发布"
                  : name === "report"
                    ? "提交举报"
                    : name === "profile"
                      ? "保存资料"
                      : labels[name]
            }}
          </button>
          <button
            v-if="name === 'login' || name === 'register'"
            type="button"
            @click="emit('open', name === 'login' ? 'register' : 'login')"
          >
            {{ name === "login" ? "注册账号" : "已有账号，去登录" }}
          </button>
        </div>
      </fieldset>
    </form>
    <output role="alert">{{ error }}</output>
  </dialog>
</template>
