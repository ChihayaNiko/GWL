import { defineStore } from "pinia";
import { ref } from "vue";
import type { Story } from "./story";
export interface Work extends Omit<Story, "turns"> {
  id: number;
  author: string;
  authorId: number | null;
  rights: string;
  downloads: number;
  likes: number;
  starred: boolean;
  mine: boolean;
  size: number;
  gameId: number;
  game: string;
  tags: string[];
  version: number;
  hearts: number;
  liked: boolean;
  commentCount: number;
}
export interface Game {
  id: number;
  name: string;
  count: number;
}
export interface Notice {
  id: number;
  text: string;
  workId: number | null;
  actorId: number;
  seen: boolean;
  createdAt: string;
}
export interface User {
  id: number;
  email: string;
  nickname: string;
  bio: string;
  avatar: string;
  role: "USER" | "ADMIN";
}
export async function api<T>(
  path: string,
  data?: object,
  key?: string,
): Promise<T> {
  const r = await fetch(
    "/" + path,
    data
      ? {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            ...(key ? { "Idempotency-Key": key } : {}),
          },
          body: JSON.stringify(data),
        }
      : {},
  );
  const value = await r.json().catch(() => null);
  if (!r.ok || !value) throw Error(value?.error || "请求失败，请刷新后重试");
  return value;
}
export const useWorkshop = defineStore("workshop", () => {
  const games = ref<Game[]>([]),
    notices = ref<Notice[]>([]);
  let request = 0;
  async function inbox() {
    const n = ++request;
    const incoming = user.value
      ? (await api<{ items: Notice[] }>("api/notifications")).items
      : [];
    if (n === request) notices.value = incoming;
  }
  const user = ref<User | null>(null),
    items = ref<Work[]>([]),
    message = ref(""),
    loaded = ref(false);
  let timer: number,
    seq = 0;
  function toast(text: string) {
    message.value = text;
    clearTimeout(timer);
    timer = window.setTimeout(() => (message.value = ""), 3000);
  }
  async function reload() {
    const n = ++seq;
    const [result, plaza] = await Promise.all([
      api<{ items: Work[] }>("list"),
      api<{ items: Game[] }>("api/games"),
    ]);
    if (n === seq) {
      items.value = result.items;
      games.value = plaza.items;
      loaded.value = true;
    }
  }
  async function account(action: string, data?: object) {
    const result = await api<{ user: User | null }>("api/" + action, data);
    user.value = result.user;
    notices.value = [];
    inbox().catch((e) => toast(e.message));
  }
  return {
    games,
    notices,
    inbox,
    user,
    items,
    loaded,
    message,
    toast,
    account,
    reload,
  };
});
