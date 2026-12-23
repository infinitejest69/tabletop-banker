import preact from "@preact/preset-vite";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [preact()],
  // While developing, run `./gradlew :server:devServer` as well.
  server: {
    proxy: { "/live": { target: "http://localhost:8080", ws: true, changeOrigin: true, rewriteWsOrigin: true } },
  },
});
