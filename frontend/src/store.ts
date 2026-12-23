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
}
export interface User {
  id: number;
  email: string;
  nickname: string;
  bio: string;
  avatar: string;
  role: "USER" | "ADMIN";
}
export async function api<T>(path: string, data?: object): Promise<T> {
  const r = await fetch(
    "/" + path,
    data
      ? {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(data),
        }
      : {},
  );
  const value = await r.json().catch(() => null);
  if (!r.ok || !value) throw Error(value?.error || "请求失败，请刷新后重试");
  return value;
}
export const useWorkshop = defineStore("workshop", () => {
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
    const result = await api<{ items: Work[] }>("list");
    if (n === seq) {
      items.value = result.items;
      loaded.value = true;
    }
  }
  async function account(action: string, data?: object) {
    const result = await api<{ user: User | null }>("api/" + action, data);
    user.value = result.user;
  }
  return { user, items, loaded, message, toast, account, reload };
});
