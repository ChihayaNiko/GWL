import { createApp } from "vue";
import { createPinia } from "pinia";
import { createRouter, createWebHashHistory } from "vue-router";
import App from "./App.vue";
import Library from "./Library.vue";
import Reports from "./Reports.vue";
import "./style.css";
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: "/", name: "discover", component: Library },
    { path: "/favorites", name: "favorites", component: Library },
    { path: "/mine", name: "mine", component: Library },
    { path: "/users/:id(\\d+)", name: "author", component: Library },
    { path: "/reports", name: "reports", component: Reports },
    { path: "/:pathMatch(.*)*", redirect: "/" },
  ],
  scrollBehavior: () => ({ top: 0 }),
});
createApp(App).use(createPinia()).use(router).mount("#app");
