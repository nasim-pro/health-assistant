import { build } from "esbuild";
import { mkdir } from "node:fs/promises";
await mkdir(".aws-sam/build", { recursive: true });
await build({ entryPoints: ["src/handler.ts"], outfile: ".aws-sam/build/handler.mjs", bundle: true, platform: "node", target: "node22", format: "esm", sourcemap: true });
