import { defineConfig } from "vite";
import eslint from "vite-plugin-eslint2";

export default defineConfig({
  base: "./",
  build: {
    sourcemap: true,
    rolldownOptions: {
      input: {
        main: "src/main/js/index.js",
      },
      output: {
        entryFileNames: "custom-header.js",
        dir: "src/main/webapp/js/bundles",
      },
    },
  },
  plugins: [
    eslint({
      build: true,
      fix: true,
      include: ["src/main/js/**/*.js"],
      cache: false,
      exclude: ["node_modules", "target"],
    }),
  ],
});
