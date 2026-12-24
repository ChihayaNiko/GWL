import { createApp } from "vue";
import { createPinia } from "pinia";
import { createRouter, createWebHashHistory } from "vue-router";
import { useWorkshop } from "./store";
import App from "./App.vue";
import Library from "./Library.vue";
import Admin from "./Admin.vue";
import Subscriptions from "./Subscriptions.vue";
import Reports from "./Reports.vue";
import Games from "./Games.vue";
import WorkPage from "./WorkPage.vue";
import Social from "./Social.vue";
import Rankings from "./Rankings.vue";
import Studio from "./Studio.vue";
import "./style.css";
import "./community.css";
import "./insights.css";
import "./management.css";
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: "/rankings", name: "rankings", component: Rankings },
    { path: "/studio", name: "studio", component: Studio },
    { path: "/games", name: "games", component: Games },
    { path: "/games/:id(\\d+)", name: "game", component: Library },
    { path: "/works/:id(\\d+)", name: "work", component: WorkPage },
    { path: "/following", name: "following", component: Social },
    { path: "/notifications", name: "notifications", component: Social },
    { path: "/", name: "discover", component: Library },
    { path: "/favorites", name: "favorites", component: Library },
    { path: "/mine", name: "mine", component: Library },
    { path: "/users/:id(\\d+)", name: "author", component: Library },
    { path: "/reports", redirect: "/admin" },
    { path: "/admin", name: "admin", component: Admin },
    { path: "/my-reports", name: "my-reports", component: Reports },
    { path: "/subscriptions", name: "subscriptions", component: Subscriptions },
    { path: "/:pathMatch(.*)*", redirect: "/" },
  ],
  scrollBehavior: () => ({ top: 0 }),
});
const pinia = createPinia();
// A notification can refer to a release made after this tab loaded.
router.beforeResolve(async (to, from) => {
  if (
    !["work", "rankings", "studio"].includes(String(to.name)) ||
    to.path === from.path
  )
    return;
  const store = useWorkshop(pinia);
  if (!store.loaded) return;
  try {
    await store.reload();
  } catch (e) {
    store.toast((e as Error).message);
    return false;
  }
});
createApp(App).use(pinia).use(router).mount("#app");
