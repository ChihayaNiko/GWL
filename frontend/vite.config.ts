import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
export default defineConfig({
  plugins: [vue()],
  server: {
    host: "127.0.0.1",
    proxy: {
      "/ws/danmaku/": {
        target: "ws://127.0.0.1:8765",
        ws: true,
        changeOrigin: true,
        configure(proxy) {
          proxy.on("proxyReqWs", (out, req) => {
            if (req.headers.origin === "http://" + req.headers.host)
              out.setHeader("Origin", "http://127.0.0.1:8765");
          });
        },
      },
      "^/(api|list|publish|withdraw|preview|star|download|report)(/|$)": {
        target: "http://127.0.0.1:8765",
        changeOrigin: true,
        configure(proxy) {
          proxy.on("proxyReq", (out, req) => {
            if (req.headers.origin === "http://" + req.headers.host)
              out.setHeader("Origin", "http://127.0.0.1:8765");
          });
        },
      },
    },
  },
});
