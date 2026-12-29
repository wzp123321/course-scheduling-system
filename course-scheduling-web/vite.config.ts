import { fileURLToPath, URL } from "node:url";
import vue from "@vitejs/plugin-vue";
import { defineConfig } from "vitest/config";

// 后端 18080 仅服务器本机/内网可达，公网需经 Nginx 对外端口 10097 反代
// 本地联调可用 VITE_PROXY_TARGET 覆盖为 http://127.0.0.1:8080/
const BACKEND = process.env.VITE_PROXY_TARGET || "http://47.116.35.76:10097/";
const BASE_PATH = "/web/courseSchedulingWeb/";

// 生产构建部署到 Nginx html/web/courseSchedulingWeb/ 子路径；开发保持根路径
export default defineConfig(({ mode }) => {
  const isProd = mode === "production";

  return {
    plugins: [vue()],

    resolve: {
      alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) },
    },

    base: isProd ? BASE_PATH : "/",

    server: {
      port: 19399,
      strictPort: true,
      proxy: {
        "/api": { target: BACKEND, changeOrigin: true },
        "/uploads": { target: BACKEND, changeOrigin: true },
      },
    },

    // 开发期预构建重依赖，减少冷启动与首次打开卡顿
    optimizeDeps: {
      include: [
        "vue",
        "vue-router",
        "pinia",
        "element-plus",
        "@element-plus/icons-vue",
        "axios",
      ],
    },

    // 生产去除 console / debugger（ElMessage 承担用户提示，不依赖 console）
    esbuild: isProd
      ? { drop: ["console", "debugger"], legalComments: "none" }
      : {},

    build: {
      outDir: "dist",
      sourcemap: false,
      target: "es2020",
      minify: "esbuild",
      cssMinify: "esbuild",
      cssCodeSplit: true,
      assetsInlineLimit: 4096, // 小于 4KB 的资源内联为 data URL，减少请求
      reportCompressedSize: true, // 构建输出 gzip 体积
      chunkSizeWarningLimit: 800, // element-plus 全量引入，单包阈值放宽
      modulePreload: { polyfill: true },

      rollupOptions: {
        output: {
          // 第三方依赖按包拆分，业务代码独立，命中浏览器长缓存
          manualChunks: {
            vue: ["vue", "vue-router", "pinia"],
            "element-plus": ["element-plus", "@element-plus/icons-vue"],
            http: ["axios"],
          },
          chunkFileNames: "assets/[name]-[hash].js",
          entryFileNames: "assets/[name]-[hash].js",
          assetFileNames: "assets/[name]-[hash][extname]",
        },
      },
    },

    test: {
      environment: "jsdom",
      include: ["src/**/__tests__/**/*.spec.ts"],
      // vue-element-plus-x 的 ESM 产物逐组件 import .css，Node 直接加载会报 Unknown file extension，交由 Vite 转换
      server: {
        deps: {
          inline: ["vue-element-plus-x"],
        },
      },
    },
  };
});
