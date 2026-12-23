import preact from "@preact/preset-vite";
import { defineConfig, type Plugin } from "vite";

/** Browsers from before 2018 ignore module scripts. */
const classicScript: Plugin = {
  name: "classic-script",
  apply: "build",
  enforce: "post",
  transformIndexHtml: (html) => html.replace(/<script type="module" crossorigin/g, "<script defer"),
};

export default defineConfig({
  plugins: [preact(), classicScript],
  // Old tablets often keep the browser engine they came with, so the page has to run there too.
  build: {
    target: ["chrome58", "safari12"],
    modulePreload: false,
    rollupOptions: { output: { format: "iife" } },
  },
  // While developing, run `./gradlew :server:devServer` as well.
  server: {
    proxy: { "/live": { target: "http://localhost:8080", ws: true, changeOrigin: true, rewriteWsOrigin: true } },
  },
});
