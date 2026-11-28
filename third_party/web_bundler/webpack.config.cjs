// The configuration the Kotlin Gradle plugin generates for a production wasmJs build.
const path = require("path");
const nodeModules = process.env.WEB_NODE_MODULES;

module.exports = {
  mode: "production",
  entry: { main: [path.resolve("kotlin/stelekit-kmp.mjs")] },
  output: {
    filename: (chunk) => (chunk.chunk.name === "main" ? "kmp.js" : "kmp-[name].js"),
    library: "kmp",
    libraryTarget: "umd",
    clean: true,
    globalObject: "globalThis",
    path: path.resolve("webpack-out"),
  },
  resolve: { modules: [nodeModules] },
  resolveLoader: { modules: [nodeModules] },
  module: { rules: [{ test: /\.m?js$/, use: ["source-map-loader"], enforce: "pre" }] },
  devtool: "source-map",
  ignoreWarnings: [
    /Failed to parse source map/,
    /Accessing import\.meta directly is unsupported \(only property access or destructuring is supported\)/,
  ],
  experiments: { asyncWebAssembly: true, topLevelAwait: true },
};
