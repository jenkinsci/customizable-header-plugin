import { defineConfig, globalIgnores } from "eslint/config";
import js from "@eslint/js";
import globals from "globals";
import { importX, createNodeResolver } from "eslint-plugin-import-x";
import eslintPluginPrettierRecommended from "eslint-plugin-prettier/recommended";

export default defineConfig([
  globalIgnores([
    "dist/**",
    "build/**",
    "node_modules/**",
    "node/**",
    "target/**",
    "work/**",
    "src/main/webapp/js/bundles/**",
  ]),
  js.configs.recommended,
  importX.flatConfigs.recommended,
  {
    files: ["**/*.{js,mjs,cjs,ts,mts,cts}"],
    plugins: { js },
    extends: ["js/recommended"],
    settings: {
      "import-x/core-modules": ["eslint/config"],
      "import-x/resolver-next": [
        createNodeResolver({
          extensions: [".js", ".mjs", ".cjs", ".ts", ".mts", ".cts"],
        }),
      ],
    },
    languageOptions: {
      globals: { ...globals.browser },
      ecmaVersion: "latest",
      sourceType: "module",
    },
    rules: {
      indent: "off",
      "no-unused-vars": "off",
      "no-console": ["warn", { allow: ["warn", "error"] }],
      "prettier/prettier": "error",
      "import-x/no-extraneous-dependencies": ["error", { devDependencies: true }],
      "import-x/unambiguous": "off",
    },
  },
  {
    files: ["**/*.cjs"],
    languageOptions: {
      globals: globals.node,
      sourceType: "script",
    },
  },
  eslintPluginPrettierRecommended,
]);
