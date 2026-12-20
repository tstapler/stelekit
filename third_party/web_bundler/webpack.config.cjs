// The configuration the Kotlin Gradle plugin generates for a production wasmJs build.
const path = require("path");
const nodeModules = process.env.WEB_NODE_MODULES;

module.exports = {
  mode: "production",
  entry: { main: [path.resolve("kotlin", process.env.WEB_ENTRY)] },
  output: {
    filename: (chunk) => (chunk.chunk.name === "main" ? "kmp.js" : "kmp-[name].js"),
    library: "kmp",
    libraryTarget: "umd",
    clean: true,
    globalObject: "globalThis",
    path: path.resolve("webpack-out"),
  },
  // "node_modules" first: packages with a nested copy of a dependency need that version, not the
  // hoisted one. The absolute path serves the entry files, which have no node_modules above them.
  resolve: { modules: ["node_modules", nodeModules] },
  resolveLoader: { modules: [nodeModules] },
  module: { rules: [{ test: /\.m?js$/, use: ["source-map-loader"], enforce: "pre" }] },
  devtool: "source-map",
  ignoreWarnings: [
    /Failed to parse source map/,
    /Accessing import\.meta directly is unsupported \(only property access or destructuring is supported\)/,
  ],
  experiments: { asyncWebAssembly: true, topLevelAwait: true },
};
