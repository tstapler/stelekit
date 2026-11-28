// Builds web_dist.tar.gz with the layout of Gradle's wasmJsBrowserDistribution.
// Usage: bun assemble.mjs <manifest.json>
import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, readFileSync, symlinkSync } from "node:fs";
import { dirname, join, resolve } from "node:path";

const manifest = JSON.parse(readFileSync(process.argv[2], "utf8"));
const work = resolve(manifest.work);
const place = (source, target) => {
  mkdirSync(dirname(target), { recursive: true });
  copyFileSync(source, target);
};
const run = (command, args, options) => {
  const result = spawnSync(command, args, { stdio: "inherit", ...options });
  if (result.status !== 0) process.exit(result.status ?? 1);
};

// webpack's input directory: compiler glue, the optimized wasm and the Skiko runtime.
for (const { source, name } of manifest.kotlin) place(source, join(work, "kotlin", name));
copyFileSync(manifest.config, join(work, "webpack.config.cjs"));

const nodeModules = resolve(manifest.nodeModules);
// Found before any node_modules further up (the developer's home, say) when the entry files import.
symlinkSync(nodeModules, join(work, "node_modules"));
run(process.execPath, [join(nodeModules, "webpack-cli/bin/cli.js"), "--config", "webpack.config.cjs"], {
  cwd: work,
  env: { ...process.env, WEB_NODE_MODULES: nodeModules },
});

const dist = join(work, "webpack-out");
for (const { source, name } of manifest.dist) place(source, join(dist, name));
for (const name of ["sqlite3-bundler-friendly.mjs", "sqlite3.wasm", "sqlite3-opfs-async-proxy.js"]) {
  place(join(nodeModules, "@sqlite.org/sqlite-wasm/sqlite-wasm/jswasm", name), join(dist, name));
}

// GNU tar: fixed order, times and owner, so equal inputs give equal bytes. macOS tar lacks the flags.
const stable =
  process.platform === "linux"
    ? ["--sort=name", "--mtime=UTC 2020-01-01", "--owner=0", "--group=0", "--numeric-owner", "--use-compress-program=gzip -n"]
    : ["-z"];
run("tar", [...stable, "-cf", resolve(manifest.out), "-C", dist, "."]);
