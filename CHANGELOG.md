# Changelog

## [0.130.0](https://github.com/tstapler/stelekit/compare/v0.129.0...v0.130.0) (2027-01-02)


### Features

* **desktop:** save pages, links and selected text from Chrome's right-click menu ([#876](https://github.com/tstapler/stelekit/issues/876)) ([91ed1d2](https://github.com/tstapler/stelekit/commit/91ed1d268fbbe4b953b56ed211759e6d88295699))

## [0.129.0](https://github.com/tstapler/stelekit/compare/v0.128.1...v0.129.0) (2027-01-01)


### Features

* strip tracking parameters from pasted and shared links ([#855](https://github.com/tstapler/stelekit/issues/855)) ([6ccdb1d](https://github.com/tstapler/stelekit/commit/6ccdb1d547b956e72329abfae473d2093ec7a14d))


### Bug Fixes

* **sync:** recover by itself after Android kills a sync, and keep retrying ([#872](https://github.com/tstapler/stelekit/issues/872)) ([f2cdc45](https://github.com/tstapler/stelekit/commit/f2cdc45cc0eecd7ca8e31fd858e02611dfefc533))

## [0.128.1](https://github.com/tstapler/stelekit/compare/v0.128.0...v0.128.1) (2026-12-31)


### Bug Fixes

* **ci:** make the Linux Bazel cache work ([#858](https://github.com/tstapler/stelekit/issues/858)) ([fccc7c1](https://github.com/tstapler/stelekit/commit/fccc7c1545aa4a728e40e8d969fad6ac85b8f1f6))
* **ci:** stop six emulator tests from waiting 45 seconds each ([#859](https://github.com/tstapler/stelekit/issues/859)) ([87a6b29](https://github.com/tstapler/stelekit/commit/87a6b29e98b3d3beadd4eb6bbfc4784d3dfd80fa))
* **editor:** keep saved links and typed text when a line is edited ([#868](https://github.com/tstapler/stelekit/issues/868)) ([ee82bb6](https://github.com/tstapler/stelekit/commit/ee82bb6378703a35f198280f8c229983e17e4eda))

## [0.128.0](https://github.com/tstapler/stelekit/compare/v0.127.14...v0.128.0) (2026-12-31)


### Features

* configurable page density with four formats ([#856](https://github.com/tstapler/stelekit/issues/856)) ([9d65edc](https://github.com/tstapler/stelekit/commit/9d65edcf2b5d2a610a15d3028afb6f3dbac1c573))


### Bug Fixes

* **ci:** restart the emulator framework before tests so apps get the full heap ([#853](https://github.com/tstapler/stelekit/issues/853)) ([8166433](https://github.com/tstapler/stelekit/commit/8166433386ac61e8e44d06bdaf2fd4a3c01d9b63))

## [0.127.14](https://github.com/tstapler/stelekit/compare/v0.127.13...v0.127.14) (2026-12-13)


### Bug Fixes

* **build:** build unzip from source on Windows instead of using a host unzip ([#843](https://github.com/tstapler/stelekit/issues/843)) ([f33ee39](https://github.com/tstapler/stelekit/commit/f33ee39dc5b97d0ed572e7b6ee97cc39ea2c53b7))
* **ci:** klib lock download retries; emulator app-heap guard ([#848](https://github.com/tstapler/stelekit/issues/848)) ([d836367](https://github.com/tstapler/stelekit/commit/d836367096e9c52027634cc0304fc8efb7ca3f1a))

## [0.127.13](https://github.com/tstapler/stelekit/compare/v0.127.12...v0.127.13) (2026-12-11)


### Bug Fixes

* **ci:** make the Bazel coverage gate fail closed ([#828](https://github.com/tstapler/stelekit/issues/828)) ([02f83f4](https://github.com/tstapler/stelekit/commit/02f83f41aa919333a058de8ed2819d0e3ba0d019))

## [0.127.12](https://github.com/tstapler/stelekit/compare/v0.127.11...v0.127.12) (2026-12-11)


### Bug Fixes

* **bench:** match Gradle JVM flags and fail on empty Bazel benchmark output ([#829](https://github.com/tstapler/stelekit/issues/829)) ([fcb546e](https://github.com/tstapler/stelekit/commit/fcb546e8e2148756c899da397ee96ca208bd60b6))
* **build:** stop the Bazel instrumented-test runner reporting false greens ([#827](https://github.com/tstapler/stelekit/issues/827)) ([4970a45](https://github.com/tstapler/stelekit/commit/4970a45b0b467ed456ce99a8aa0cd65f0ca261f2))
* **desktop:** follow-ups to Bazel dmg/msi packaging ([#822](https://github.com/tstapler/stelekit/issues/822)) ([#826](https://github.com/tstapler/stelekit/issues/826)) ([a5ebdc6](https://github.com/tstapler/stelekit/commit/a5ebdc64239d3e525cf6c5edfc50ace7aa7210a4))

## [0.127.11](https://github.com/tstapler/stelekit/compare/v0.127.10...v0.127.11) (2026-12-09)


### Bug Fixes

* Library delete and thumbnails, onboarding and vault loading, asset run marker ([#818](https://github.com/tstapler/stelekit/issues/818)) ([e291b04](https://github.com/tstapler/stelekit/commit/e291b04139a7c063b549b75ac7686c31e3d95174))

## [0.127.10](https://github.com/tstapler/stelekit/compare/v0.127.9...v0.127.10) (2026-12-08)


### Bug Fixes

* **assets:** stop rebuilding the asset stack on every recomposition ([#816](https://github.com/tstapler/stelekit/issues/816)) ([674a13a](https://github.com/tstapler/stelekit/commit/674a13a902efe412118699852c3614711644d33f))

## [0.127.9](https://github.com/tstapler/stelekit/compare/v0.127.8...v0.127.9) (2026-12-08)


### Bug Fixes

* **onboarding:** load the graph when onboarding finishes without picking a folder ([#812](https://github.com/tstapler/stelekit/issues/812)) ([fea5ddd](https://github.com/tstapler/stelekit/commit/fea5ddde97e391fd784b57e311285105d4db7c42))

## [0.127.8](https://github.com/tstapler/stelekit/compare/v0.127.7...v0.127.8) (2026-12-04)


### Bug Fixes

* **release:** build the Android release APK with Gradle again ([#807](https://github.com/tstapler/stelekit/issues/807)) ([fe6af42](https://github.com/tstapler/stelekit/commit/fe6af422b78402fbb67de4aac6cc3cdd004a2558))

## [0.127.7](https://github.com/tstapler/stelekit/compare/v0.127.6...v0.127.7) (2026-12-04)


### Bug Fixes

* **android:** keep the model download when a graph's tasks are paused or removed ([#803](https://github.com/tstapler/stelekit/issues/803)) ([ceb838a](https://github.com/tstapler/stelekit/commit/ceb838ad8c303ac6f5d2a943922617398919cabb))
* **web:** preserve user activation for mounted folder reconnect ([98ed2dd](https://github.com/tstapler/stelekit/commit/98ed2dd20368b441478faff038e1f77b0175b94a))

## [0.127.6](https://github.com/tstapler/stelekit/compare/v0.127.5...v0.127.6) (2026-12-02)


### Bug Fixes

* **web:** warn instead of blocking boot when the linked folder can't be read ([#799](https://github.com/tstapler/stelekit/issues/799)) ([9cfd318](https://github.com/tstapler/stelekit/commit/9cfd318761ca91d404c2601b4a1d0f069a52cf4d))

## [0.127.5](https://github.com/tstapler/stelekit/compare/v0.127.4...v0.127.5) (2026-12-01)


### Bug Fixes

* **db:** keep a failed statement from breaking later saves on desktop ([#796](https://github.com/tstapler/stelekit/issues/796)) ([60c59c2](https://github.com/tstapler/stelekit/commit/60c59c2097bd824f9484f8a1dd51c253f28d2945))

## [0.127.4](https://github.com/tstapler/stelekit/compare/v0.127.3...v0.127.4) (2026-12-01)


### Bug Fixes

* **db:** stop saves failing after a rejected FTS statement poisons a connection ([#793](https://github.com/tstapler/stelekit/issues/793)) ([a5e9c51](https://github.com/tstapler/stelekit/commit/a5e9c51b3efb881fd0abcaee24294fbdf212cae4))

## [0.127.3](https://github.com/tstapler/stelekit/compare/v0.127.2...v0.127.3) (2026-12-01)


### Bug Fixes

* **android:** run every Android unit test under Bazel; fix two bugs that exposed ([#786](https://github.com/tstapler/stelekit/issues/786)) ([c0bf1e9](https://github.com/tstapler/stelekit/commit/c0bf1e9ddc6a9d6366fa7ad27281dfb928e67349))
* **sketch:** stop phone chrome overlapping itself, the title bar and a drawing ([#790](https://github.com/tstapler/stelekit/issues/790)) ([a29a326](https://github.com/tstapler/stelekit/commit/a29a3265c16e4c52ad466d68e5aed7767b20ba8f))
* **table:** do not ignore an outside edit after a dropped undo emission ([#789](https://github.com/tstapler/stelekit/issues/789)) ([bed4317](https://github.com/tstapler/stelekit/commit/bed43170e1d0431aada89ceba8855d1a7e14853a))

## [0.127.2](https://github.com/tstapler/stelekit/compare/v0.127.1...v0.127.2) (2026-12-01)


### Bug Fixes

* **bazel:** rebuild //kmp:web_app when its sources change ([#776](https://github.com/tstapler/stelekit/issues/776)) ([23c9015](https://github.com/tstapler/stelekit/commit/23c90150d64fd22810fb435134884c4a27b74350))
* **scheduling:** follow-up to [#771](https://github.com/tstapler/stelekit/issues/771) — accurate runBlocking reasons and two cancel-safety fixes ([#774](https://github.com/tstapler/stelekit/issues/774)) ([aa3d31d](https://github.com/tstapler/stelekit/commit/aa3d31d71d62a8bece0f71f0dd7c71d60ba87b49))
* **scheduling:** remove runBlocking from sync scheduler and make scheduling tests deterministic ([#771](https://github.com/tstapler/stelekit/issues/771)) ([5e67595](https://github.com/tstapler/stelekit/commit/5e67595d93450309f95abd43cbd36687e101a94e))
* **web:** bound linked-folder reconnection at startup ([6e97a3c](https://github.com/tstapler/stelekit/commit/6e97a3cfa2a0dc412dd2d59297e0dd3712646179))
* **web:** keep sketch writes parked during a git sync ([#783](https://github.com/tstapler/stelekit/issues/783)) ([4877708](https://github.com/tstapler/stelekit/commit/4877708b2a4708f817494f71aa9c936961b5a41a))
* **web:** Mermaid rendering and two other web-only bugs; run the whole web test suite ([#782](https://github.com/tstapler/stelekit/issues/782)) ([051a78c](https://github.com/tstapler/stelekit/commit/051a78c3bf7ea1c82ebceb05bfaea85a01913913))
* **web:** report startup stages while loading ([6b73053](https://github.com/tstapler/stelekit/commit/6b73053ed4cfda3238a52d8cc72dd8cb032dc01f))
* **web:** survive an unreadable folder link after boot; repair main's web tests ([#785](https://github.com/tstapler/stelekit/issues/785)) ([788972d](https://github.com/tstapler/stelekit/commit/788972db50ed2e2a36a71d28a0b144e809205aef))

## [0.127.1](https://github.com/tstapler/stelekit/compare/v0.127.0...v0.127.1) (2026-11-26)


### Bug Fixes

* **sketch:** no duplicate dimension annotations; keep room labels clear of furniture ([#766](https://github.com/tstapler/stelekit/issues/766)) ([6c52a3b](https://github.com/tstapler/stelekit/commit/6c52a3b7a187aedefab85ec33c031785103fbeeb))

## [0.127.0](https://github.com/tstapler/stelekit/compare/v0.126.0...v0.127.0) (2026-11-26)


### Features

* **sketch:** ship the sketch CLI in the desktop app as 'stelekit sketch' ([#762](https://github.com/tstapler/stelekit/issues/762)) ([2b79db4](https://github.com/tstapler/stelekit/commit/2b79db40dcc0c8558abb118815f0ba97840d5f4d))

## [0.126.0](https://github.com/tstapler/stelekit/compare/v0.125.0...v0.126.0) (2026-11-25)


### Features

* **table:** sheet editor UI, PR-C (flags off by default) ([#755](https://github.com/tstapler/stelekit/issues/755)) ([d710eba](https://github.com/tstapler/stelekit/commit/d710eba724b01da94b173b7c39b98a7711649255))


### Bug Fixes

* **sketch:** chip row overlap on phones; name and rename sheets ([#757](https://github.com/tstapler/stelekit/issues/757)) ([a81f655](https://github.com/tstapler/stelekit/commit/a81f655aef1d3789cd459d00d964dcc480e435ff))

## [0.125.0](https://github.com/tstapler/stelekit/compare/v0.124.0...v0.125.0) (2026-11-25)


### Features

* **sketch:** agent edit/diff CLI and AI-provenance review (E8) ([#747](https://github.com/tstapler/stelekit/issues/747)) ([9ad2c72](https://github.com/tstapler/stelekit/commit/9ad2c72c17c50afadb9ae516b722fd2171dae03c))
* **sketch:** draw dimension annotations in exports, embed previews and the CLI ([#737](https://github.com/tstapler/stelekit/issues/737)) ([e64d311](https://github.com/tstapler/stelekit/commit/e64d3112e3a30ecb57450e4fbc5f834531231de1))
* **sketch:** elbow connector router (E11) ([#750](https://github.com/tstapler/stelekit/issues/750)) ([d2777f8](https://github.com/tstapler/stelekit/commit/d2777f857d3630a6b594e16981b6d43401950ff4))
* **sketch:** element-level merge for two devices editing one sheet (E14) ([#753](https://github.com/tstapler/stelekit/issues/753)) ([c46d490](https://github.com/tstapler/stelekit/commit/c46d4906d1c9a5ded0fd4edd6f37da5647a719a6))
* **sketch:** headless CLI, format spec and agent skill for external agents ([#734](https://github.com/tstapler/stelekit/issues/734)) ([2ff7f79](https://github.com/tstapler/stelekit/commit/2ff7f79237226ded2915245c1a64e78d7d2f021b))
* **sketch:** index sketch text into global search (E8) ([#746](https://github.com/tstapler/stelekit/issues/746)) ([46d6880](https://github.com/tstapler/stelekit/commit/46d68808d311cab1321007d65445d2fb31966f95))
* **sketch:** metric units and Measure mode for the dimension editor ([#738](https://github.com/tstapler/stelekit/issues/738)) ([c4769ad](https://github.com/tstapler/stelekit/commit/c4769adbb398194ebdc358e8e172019f53679db2))
* **sketch:** photo underlay with two-point scale calibration (E5) ([#742](https://github.com/tstapler/stelekit/issues/742)) ([b80300d](https://github.com/tstapler/stelekit/commit/b80300de2ba6c3d84ef189dc9d54efdc5fa2c891))
* **sketch:** real-world snapping (endpoint, midpoint, intersection, perpendicular, tangent, coarse grid) ([#740](https://github.com/tstapler/stelekit/issues/740)) ([521cdd7](https://github.com/tstapler/stelekit/commit/521cdd7a3acc5e92be07fbd69954dcbdfdd81b4e))
* **sketch:** rotate any selection, typed angle, snap steps (E9) ([#749](https://github.com/tstapler/stelekit/issues/749)) ([351b5ed](https://github.com/tstapler/stelekit/commit/351b5ed7fd302d97cdbb4c61ad086fa0e9b77fba))
* **sketch:** sheet scale, paper, title block and PDF export (E7) ([#745](https://github.com/tstapler/stelekit/issues/745)) ([a76d067](https://github.com/tstapler/stelekit/commit/a76d067e248e6b23b6c9b755ce95a6c05039fbd8))
* **sketch:** sketch outline, add-shape-at, 48 dp chips (E12 accessibility) ([#752](https://github.com/tstapler/stelekit/issues/752)) ([8c724d7](https://github.com/tstapler/stelekit/commit/8c724d779cc97579439c08c9a4450b11ba607c1e))
* **sketch:** stylus palm rejection while the pen hovers (E12) ([#751](https://github.com/tstapler/stelekit/issues/751)) ([52c0bba](https://github.com/tstapler/stelekit/commit/52c0bba8d073c313777d9c91c44e1ff50b84511c))
* **sketch:** walls, hosted openings, room area and a starter symbol library (E6, E13) ([#743](https://github.com/tstapler/stelekit/issues/743)) ([c606db4](https://github.com/tstapler/stelekit/commit/c606db4e8f622ca0d1cd721b6e65557bc10b28d0))
* **table:** PR-A lossless table engine, formula engine, undo seam (flags off) ([#744](https://github.com/tstapler/stelekit/issues/744)) ([b19ed5e](https://github.com/tstapler/stelekit/commit/b19ed5ef5be153a80e4ac4aa2f69d35bbec54bc2))
* **table:** PR-B inline cell editing (flag off by default) ([#754](https://github.com/tstapler/stelekit/issues/754)) ([9a53076](https://github.com/tstapler/stelekit/commit/9a530768c04af392139a4a213b871fe18856036b))


### Bug Fixes

* **sketch:** close v2 editor dimension, text and selection gaps ([#735](https://github.com/tstapler/stelekit/issues/735)) ([d2a63d5](https://github.com/tstapler/stelekit/commit/d2a63d50c2fe85ba35b609772df2298372236410))
* **sketch:** embed phone-render test passes without Roborazzi record mode ([#741](https://github.com/tstapler/stelekit/issues/741)) ([b83fd33](https://github.com/tstapler/stelekit/commit/b83fd33ebc4d4e1e5894cd8639d7f6db7dd05369))
* **web:** bound SQLite startup and preserve graphs on failure ([2231286](https://github.com/tstapler/stelekit/commit/22312861da170d9439522eb62dd8fe08fd2473fd))

## [0.124.0](https://github.com/tstapler/stelekit/compare/v0.123.0...v0.124.0) (2026-11-24)


### Features

* **sketch:** persistent dimension annotations on technical sheets ([#726](https://github.com/tstapler/stelekit/issues/726)) ([b165ad0](https://github.com/tstapler/stelekit/commit/b165ad062be74c43af26c6dd2228ff6d0332377f))


### Bug Fixes

* **sketch:** text auto-size, corner resize scales font, size controls ([#727](https://github.com/tstapler/stelekit/issues/727)) ([bfc916c](https://github.com/tstapler/stelekit/commit/bfc916c5121b8076e9a64fc7c050a5ba95d07139))

## [0.123.0](https://github.com/tstapler/stelekit/compare/v0.122.0...v0.123.0) (2026-11-24)


### Features

* **sketch:** measurement units switch, live reading, exact typed lengths, symbol keys ([#725](https://github.com/tstapler/stelekit/issues/725)) ([cc22178](https://github.com/tstapler/stelekit/commit/cc22178b53c153e1d9ad07b06fe498ceba950f1c))


### Bug Fixes

* **tables:** drop archive right-click on tables; open links in the headerless fallback ([#724](https://github.com/tstapler/stelekit/issues/724)) ([472f293](https://github.com/tstapler/stelekit/commit/472f2932b1b981cb67fbf202ae94e2f0f39058a5))

## [0.122.0](https://github.com/tstapler/stelekit/compare/v0.121.0...v0.122.0) (2026-11-23)


### Features

* **sketch:** snap guides, handles follow preview, quarter-turn snap, touch snap pause ([#723](https://github.com/tstapler/stelekit/issues/723)) ([23c9ad8](https://github.com/tstapler/stelekit/commit/23c9ad893259dc1f5c00aab5483c3afa831a15d1))
* **sketch:** touch magnifier loupe for precise finger drags ([#719](https://github.com/tstapler/stelekit/issues/719)) ([34bc1da](https://github.com/tstapler/stelekit/commit/34bc1da1dac6c520dc574679b38ecb9255444385))


### Bug Fixes

* **sketch:** snap handle resizes; live-preview snapping ([#718](https://github.com/tstapler/stelekit/issues/718)) ([5df6335](https://github.com/tstapler/stelekit/commit/5df6335a6d169705f1d0055f087a29ba18f5f30b))
* **tables:** open links and URLs tapped inside table cells ([#721](https://github.com/tstapler/stelekit/issues/721)) ([a10038b](https://github.com/tstapler/stelekit/commit/a10038b36aa6378feec7c3f31a62fd4092802843))

## [0.121.0](https://github.com/tstapler/stelekit/compare/v0.120.0...v0.121.0) (2026-11-23)


### Features

* **sketch:** on-canvas dimension pills and technical chips ([#713](https://github.com/tstapler/stelekit/issues/713)) ([9f7310d](https://github.com/tstapler/stelekit/commit/9f7310dce4a42767677528d95a86f79e14407336))


### Bug Fixes

* **tables:** shared column widths, wrapping, GFM alignment, inline markdown, table settings ([#714](https://github.com/tstapler/stelekit/issues/714)) ([7a9e8fc](https://github.com/tstapler/stelekit/commit/7a9e8fc68e255b116e09c018e536bc469022ab1a))

## [0.120.0](https://github.com/tstapler/stelekit/compare/v0.119.0...v0.120.0) (2026-11-22)


### Features

* **sketch:** revamp the mobile tool strip, top bar, panel tabs and menu ([#707](https://github.com/tstapler/stelekit/issues/707)) ([17ef327](https://github.com/tstapler/stelekit/commit/17ef327eef35bef7655564b4c809a48159b22562))


### Bug Fixes

* **sketch:** mobile chrome review fixes (L1-L3, A1-A10) ([#711](https://github.com/tstapler/stelekit/issues/711)) ([7431a49](https://github.com/tstapler/stelekit/commit/7431a49642b8f471bdd75a7514e8e64f7ad82680))
* **sketch:** touch targets were sized in pixels, not dp, so handles and shapes were hard to hit on a phone ([#706](https://github.com/tstapler/stelekit/issues/706)) ([6b00bac](https://github.com/tstapler/stelekit/commit/6b00bac1b5279758ff50f6820d57f763d1277137))

## [0.119.0](https://github.com/tstapler/stelekit/compare/v0.118.0...v0.119.0) (2026-11-21)


### Features

* **sketch:** feature tours, Help and search for the editor ([#704](https://github.com/tstapler/stelekit/issues/704)) ([5161bc3](https://github.com/tstapler/stelekit/commit/5161bc3f6f0339b2fa30cbae417ad05d58d425cc))

## [0.118.0](https://github.com/tstapler/stelekit/compare/v0.117.0...v0.118.0) (2026-11-21)


### Features

* **sketch:** drag a single vertex of the selected line on touch ([#703](https://github.com/tstapler/stelekit/issues/703)) ([af79919](https://github.com/tstapler/stelekit/commit/af79919d2ca9071bbd6deec37706b10d9471d933))
* **sketch:** element size fields in the Style tab ([#701](https://github.com/tstapler/stelekit/issues/701)) ([be5d877](https://github.com/tstapler/stelekit/commit/be5d8773be228ee39626c699cf67bdf71ee931e7))
* **sketch:** mount the Technical data tab and draw the tool strip icons ([#696](https://github.com/tstapler/stelekit/issues/696)) ([d93de68](https://github.com/tstapler/stelekit/commit/d93de6874fe3cd1f4d172e07ca5f3076654107d2))
* **web:** ?diag on-screen load diagnostics ([#702](https://github.com/tstapler/stelekit/issues/702)) ([edae995](https://github.com/tstapler/stelekit/commit/edae9954b25c91ff899a3202407e6e84f2e9c634))


### Bug Fixes

* **ci:** isolate startup browser check from host runner ([9bd289d](https://github.com/tstapler/stelekit/commit/9bd289df6aa08f764ac954257aff2d732d6450bb))
* **web:** keep the loading overlay until the app mounts, with progress ([#694](https://github.com/tstapler/stelekit/issues/694)) ([e199402](https://github.com/tstapler/stelekit/commit/e19940202147feb6d75b4af6693c76bca2b31813))
* **web:** network-first app shell so a deploy can't strand returning users ([#700](https://github.com/tstapler/stelekit/issues/700)) ([20a2317](https://github.com/tstapler/stelekit/commit/20a23172eecf9401021aa5481b3df25f3f83b343))
* **web:** preserve isolation headers and harden cached startup ([282395d](https://github.com/tstapler/stelekit/commit/282395d67d4105b3101860b65a8ab84fdf875d76))

## [0.117.0](https://github.com/tstapler/stelekit/compare/v0.116.0...v0.117.0) (2026-11-20)


### Features

* **sketch:** delete a sketch from the Sketches list, with its files ([#691](https://github.com/tstapler/stelekit/issues/691)) ([e455616](https://github.com/tstapler/stelekit/commit/e4556160682a3935c6ce7d77467ff1bf195d1e12))


### Bug Fixes

* **web:** remove stale retired coi-serviceworker that blanks the app ([#692](https://github.com/tstapler/stelekit/issues/692)) ([2ce97b6](https://github.com/tstapler/stelekit/commit/2ce97b6b261df29c74674eec0e9045274e9910f1))

## [0.116.0](https://github.com/tstapler/stelekit/compare/v0.115.1...v0.116.0) (2026-11-19)


### Features

* **sketch:** per-sheet Technical switch enables the constraint tools and inch dimensions ([#689](https://github.com/tstapler/stelekit/issues/689)) ([091d0c4](https://github.com/tstapler/stelekit/commit/091d0c45e00b96d4d50d07e5c932e32059f4a08a))

## [0.115.1](https://github.com/tstapler/stelekit/compare/v0.115.0...v0.115.1) (2026-11-19)


### Bug Fixes

* **sketch:** live shape preview follows the drag, larger toolbar glyphs, mic hidden on sketch screen ([#687](https://github.com/tstapler/stelekit/issues/687)) ([a9eee61](https://github.com/tstapler/stelekit/commit/a9eee6142d6ad2c954444f3f7e62cca73a1414a9))

## [0.115.0](https://github.com/tstapler/stelekit/compare/v0.114.0...v0.115.0) (2026-11-19)


### Features

* **sketch:** v2 sketch engine with Excalidraw interchange and 2D constraints ([#685](https://github.com/tstapler/stelekit/issues/685)) ([793b6a0](https://github.com/tstapler/stelekit/commit/793b6a006d0947f2e58bd292cca294244af6d8d4))

## [0.114.0](https://github.com/tstapler/stelekit/compare/v0.113.3...v0.114.0) (2026-11-16)


### Features

* **annotator:** edit measurement values and multi-distance calibration ([#679](https://github.com/tstapler/stelekit/issues/679)) ([5dccd04](https://github.com/tstapler/stelekit/commit/5dccd04336a1089737adf980b19ec734cc2cf7b2))
* **annotator:** one-shot tools, auto-return to Select, pasteboard zoom-out, accessible toolbar (E2) ([#678](https://github.com/tstapler/stelekit/issues/678)) ([657e1ca](https://github.com/tstapler/stelekit/commit/657e1ca988de8b2f84605fdff7e55e85cca68c0e))
* **camera:** lens switching and capture lens metadata ([#680](https://github.com/tstapler/stelekit/issues/680)) ([36cc2c2](https://github.com/tstapler/stelekit/commit/36cc2c286631a1b2e36272839234dc85751a4331))


### Bug Fixes

* **sync:** round-2 review of [#682](https://github.com/tstapler/stelekit/issues/682) (claim atomicity, wired lock removal, mac/win liveness, reload unit) ([#683](https://github.com/tstapler/stelekit/issues/683)) ([b314907](https://github.com/tstapler/stelekit/commit/b314907c8c2f65d7139b257068a62a9d9a4109cd))
* **sync:** single-flight gate and safe lock recovery ([#682](https://github.com/tstapler/stelekit/issues/682)) ([abba657](https://github.com/tstapler/stelekit/commit/abba65718b4d31a44827d243289eadc5e81e52da))

## [0.113.3](https://github.com/tstapler/stelekit/compare/v0.113.2...v0.113.3) (2026-11-14)


### Bug Fixes

* **sync:** track disk content the DB hasn't applied; reload on every merge exit ([#676](https://github.com/tstapler/stelekit/issues/676)) ([5867273](https://github.com/tstapler/stelekit/commit/58672732eca30c54e835a1e059077a6d1ec213dc))

## [0.113.2](https://github.com/tstapler/stelekit/compare/v0.113.1...v0.113.2) (2026-11-14)


### Bug Fixes

* **ci:** let diffCoverage run when an Android-only diff selects no JVM tests ([#668](https://github.com/tstapler/stelekit/issues/668)) ([84e0fb9](https://github.com/tstapler/stelekit/commit/84e0fb9359e86fd528a960a7f90e3683c19aed41))
* flaky OneShotSkipTest and CaptureSocketListenerTest root causes ([#667](https://github.com/tstapler/stelekit/issues/667)) ([fb5cced](https://github.com/tstapler/stelekit/commit/fb5cced28b66624e89a2b7404aee02545efb8a47))
* **jobs:** serialize WorkManagerTaskScheduler operations across instances ([#665](https://github.com/tstapler/stelekit/issues/665)) ([1b3d94e](https://github.com/tstapler/stelekit/commit/1b3d94e3aea5e1e8c5e9ed1cec0d19fc20f3088a))
* **ml:** pin depth model URL and verify SHA-256 before install ([#664](https://github.com/tstapler/stelekit/issues/664)) ([7edd63b](https://github.com/tstapler/stelekit/commit/7edd63b17bdc2e8f99922d2c6c602092a26cea43))
* **sync:** GitSyncWorker honors enabled and KnownScopes ([#666](https://github.com/tstapler/stelekit/issues/666)) ([c5ac2c1](https://github.com/tstapler/stelekit/commit/c5ac2c11eba5d5b432aa11f830eada8db123c24d))

## [0.113.1](https://github.com/tstapler/stelekit/compare/v0.113.0...v0.113.1) (2026-11-13)


### Bug Fixes

* **sketch:** visible delete button and native journal sketch preview ([#671](https://github.com/tstapler/stelekit/issues/671)) ([bea8f57](https://github.com/tstapler/stelekit/commit/bea8f57a11e951f728afde96bb4d50c0112fafa8))
* **sync:** skip binary files in the conflict-marker scan ([#670](https://github.com/tstapler/stelekit/issues/670)) ([7a2a49a](https://github.com/tstapler/stelekit/commit/7a2a49a53bba8a740687194fc0e72ee0d7415480))

## [0.113.0](https://github.com/tstapler/stelekit/compare/v0.112.0...v0.113.0) (2026-11-13)


### Features

* **sketch:** mobile-friendly editor (drag-to-draw, handles, snap feedback) ([#663](https://github.com/tstapler/stelekit/issues/663)) ([9451300](https://github.com/tstapler/stelekit/commit/9451300171a06aa726d027543e8e4067153717e1))


### Bug Fixes

* **sync:** never leave sync stuck running; surface conflicts and failures ([#662](https://github.com/tstapler/stelekit/issues/662)) ([d1a0290](https://github.com/tstapler/stelekit/commit/d1a02907d022130991aad7abe8c56f8d2fcf46df))

## [0.112.0](https://github.com/tstapler/stelekit/compare/v0.111.0...v0.112.0) (2026-11-13)


### Features

* **annotate:** learned camera profiles pre-seed lens k (measure v1d) ([#660](https://github.com/tstapler/stelekit/issues/660)) ([479fa07](https://github.com/tstapler/stelekit/commit/479fa079adfad04b6cfef6f2c9b16effced1baab))

## [0.111.0](https://github.com/tstapler/stelekit/compare/v0.110.0...v0.111.0) (2026-11-13)


### Features

* **scheduling:** background task scheduling port with configurable git sync ([#642](https://github.com/tstapler/stelekit/issues/642)) ([9656e5e](https://github.com/tstapler/stelekit/commit/9656e5e3f6647acb6947610ca905c90114cf1641))
* **sketch:** one-tap New sketch, journal embeds, fix project list layout ([#650](https://github.com/tstapler/stelekit/issues/650)) ([63be14a](https://github.com/tstapler/stelekit/commit/63be14a27beb1a199ca38010098c5ce139ab5a8f))

## [0.110.0](https://github.com/tstapler/stelekit/compare/v0.109.0...v0.110.0) (2026-11-12)


### Features

* **annotate:** height offset for raised objects (measure v1, epic 3) ([#646](https://github.com/tstapler/stelekit/issues/646)) ([bdccae9](https://github.com/tstapler/stelekit/commit/bdccae9a09ea4cbca48adb29c28537790f1b9dd8))
* **annotate:** paper/card plane homography calibration (measure v1, epic 4) ([#647](https://github.com/tstapler/stelekit/issues/647)) ([de599cc](https://github.com/tstapler/stelekit/commit/de599cc5b57cfa8f2884ec8f27707c16194a9513))
* **annotate:** plane centre check, per-tick residuals, accuracy lines (measure v1 follow-up) ([#649](https://github.com/tstapler/stelekit/issues/649)) ([224a660](https://github.com/tstapler/stelekit/commit/224a660a0551b30951a6f3caa562d25e19a87b1a))
* **annotate:** reliability warnings on measurement pill and status area (measure v1, epic 2) ([#645](https://github.com/tstapler/stelekit/issues/645)) ([3c2b27a](https://github.com/tstapler/stelekit/commit/3c2b27a304a88669f4306667111ec85fc2924787))

## [0.109.0](https://github.com/tstapler/stelekit/compare/v0.108.0...v0.109.0) (2026-11-12)


### Features

* **annotate:** annotate existing images from viewer, inline block and Library ([#639](https://github.com/tstapler/stelekit/issues/639)) ([fae2f1b](https://github.com/tstapler/stelekit/commit/fae2f1b4f7b9cca28790daa768fc4c10c1128350))
* **annotate:** mark multiple ruler ticks to calibrate (measure v1, epic 1) ([#644](https://github.com/tstapler/stelekit/issues/644)) ([2c96436](https://github.com/tstapler/stelekit/commit/2c96436cd4f8176e65ef436c2a4cfc7a6bc16b77))
* **annotate:** multi-point ruler calibration + radial lens correction (basis v2) ([#638](https://github.com/tstapler/stelekit/issues/638)) ([72f01e9](https://github.com/tstapler/stelekit/commit/72f01e9a02d3e440cc20e0bbc9735ff6561efffd))
* **annotate:** zoom and pan the image in the annotation editor ([#641](https://github.com/tstapler/stelekit/issues/641)) ([ed9f861](https://github.com/tstapler/stelekit/commit/ed9f861400a4e43157a90759e1373259a66f7d38))
* **settings:** Labs toggle for home project sketching (5.0b) ([#633](https://github.com/tstapler/stelekit/issues/633)) ([8ca5b65](https://github.com/tstapler/stelekit/commit/8ca5b65950f9b4278d1c7988a5588cce4cc2a034))


### Bug Fixes

* **library:** index existing assets in release builds ([#637](https://github.com/tstapler/stelekit/issues/637)) ([f91af56](https://github.com/tstapler/stelekit/commit/f91af564d72c5559ae239e08ac74e9147cbdcc31))

## [0.108.0](https://github.com/tstapler/stelekit/compare/v0.107.0...v0.108.0) (2026-11-11)


### Features

* **annotate:** 6.4b+6.4c complete, 6.4d PARTIAL (persistence queue, leave dialog, export scaling) ([#609](https://github.com/tstapler/stelekit/issues/609)) ([552b531](https://github.com/tstapler/stelekit/commit/552b5318197e144ddec63590d0da05afd5bde959))
* **annotate:** 6.4d rest - export label text, EXIF, bounded decode, OOM guard, themed Drive icon ([#623](https://github.com/tstapler/stelekit/issues/623)) ([aae264a](https://github.com/tstapler/stelekit/commit/aae264aed1dec27eb648cb67eced46866e3aaff0))
* **annotate:** non-drag crosshair placement (home-sketch 6.5a/6.5b) ([#624](https://github.com/tstapler/stelekit/issues/624)) ([69bcf66](https://github.com/tstapler/stelekit/commit/69bcf66e8d745cc49f9fce5e11f839d168ae8e84))
* **asset:** keep drawings and sketch files out of the cloud pipeline (sketch story 0.3) ([#573](https://github.com/tstapler/stelekit/issues/573)) ([e4306cd](https://github.com/tstapler/stelekit/commit/e4306cd7436c5b0280beea281d0b2f109ac05297))
* **bench:** unified CPU+memory benchmark harness, budgets and gates (Epic B) ([#564](https://github.com/tstapler/stelekit/issues/564)) ([e0dfd46](https://github.com/tstapler/stelekit/commit/e0dfd46bde11f5a78c23bb18d42fb7c9df8c41b6))
* **calibration:** calibration basis version, service and sidecar marker (home-sketch 6.2a/6.2b) ([#603](https://github.com/tstapler/stelekit/issues/603)) ([b0b8d56](https://github.com/tstapler/stelekit/commit/b0b8d56765142a1fbefb796194e6a8a6e42446e3))
* **home-sketch:** attach drawing sheets to a project (5.9d) ([#629](https://github.com/tstapler/stelekit/issues/629)) ([727afe2](https://github.com/tstapler/stelekit/commit/727afe2f126fa0c57f97df2e9fa89c3f85ac6f75))
* **home-sketch:** collector stages complete and closet end-to-end golden (5.8) ([#610](https://github.com/tstapler/stelekit/issues/610)) ([046953e](https://github.com/tstapler/stelekit/commit/046953e492267ddcf941bf8446cc3c3a99f0bef3))
* **home-sketch:** digest renderer, LLM payload and outbound gate (5.5a, 5.5b) ([#590](https://github.com/tstapler/stelekit/issues/590)) ([2c94b67](https://github.com/tstapler/stelekit/commit/2c94b672bef6115347a688c73465c4245b7461b9))
* **home-sketch:** DigestWriter owned digest page (5.4c) ([#595](https://github.com/tstapler/stelekit/issues/595)) ([0d6eadc](https://github.com/tstapler/stelekit/commit/0d6eadcd38fa904539e074dc06fc85e551c1fd93))
* **home-sketch:** in-app registry and constraint editor (5.9e) ([#627](https://github.com/tstapler/stelekit/issues/627)) ([00139a9](https://github.com/tstapler/stelekit/commit/00139a9b7a458ee498c749d04f81d6ad403941e6))
* **home-sketch:** owned-page writer, guard, active replace (5.4a/5.4b) ([#589](https://github.com/tstapler/stelekit/issues/589)) ([073f90c](https://github.com/tstapler/stelekit/commit/073f90c6d4429c119298e605fe0d417f3be05c1c))
* **home-sketch:** PNG calibration and dimension tagging in drawing import (4.5b) ([#630](https://github.com/tstapler/stelekit/issues/630)) ([bb2daf1](https://github.com/tstapler/stelekit/commit/bb2daf166ed80bbe273c31bdf2cbb5666168b2b9))
* **home-sketch:** post-sync project spine and homeSketch settings (5.0, 5.7a) ([#577](https://github.com/tstapler/stelekit/issues/577)) ([8a94387](https://github.com/tstapler/stelekit/commit/8a94387aa222a5dd36688e6021829bffe0a99557))
* **home-sketch:** project list, creation and settings UI (5.9a) + outbound preview dialog (5.6c) ([#601](https://github.com/tstapler/stelekit/issues/601)) ([f95a146](https://github.com/tstapler/stelekit/commit/f95a146ac80f0754be9e445589f98af25125356b))
* **home-sketch:** relevance + loop safety + two-device convergence (5.7b) ([#612](https://github.com/tstapler/stelekit/issues/612)) ([6cb3685](https://github.com/tstapler/stelekit/commit/6cb368546d64758eeb74ac4f5dda5f2bbfc61828))
* **home-sketch:** sidecar bundle, store, three-way reconcile (2.4, 2.5) ([#605](https://github.com/tstapler/stelekit/issues/605)) ([a857261](https://github.com/tstapler/stelekit/commit/a8572611c9340714931898a777ad31de10e2c346))
* **home-sketch:** source binding, choose wiki pages and read them safely (5.9b) ([#608](https://github.com/tstapler/stelekit/issues/608)) ([fa08274](https://github.com/tstapler/stelekit/commit/fa082745d3b496ab274a053af79f6186a4e3a512))
* **home-sketch:** YAML snapshot picker + registry/FusionSpec source wired into post-sync job (5.9c) ([#616](https://github.com/tstapler/stelekit/issues/616)) ([54f059f](https://github.com/tstapler/stelekit/commit/54f059f3517659d20af72573b5772b7d87db04ff))
* **library:** one Library for Gallery and Assets, grouped nav (Epic D) ([#565](https://github.com/tstapler/stelekit/issues/565)) ([c963b6c](https://github.com/tstapler/stelekit/commit/c963b6cd2b32677a1aa1944a0a7d7952f17db709))
* **library:** parity table green, retire Gallery/Assets, Sketch/Drawing class (6.7, 6.8) ([#604](https://github.com/tstapler/stelekit/issues/604)) ([f95852b](https://github.com/tstapler/stelekit/commit/f95852bfec880ad06c2e4c90dad857ff46fb3e90))
* **llm:** PROJECT_ANALYSIS feature, picker and acknowledgement (home-sketch 5.6a) ([#588](https://github.com/tstapler/stelekit/issues/588)) ([28b0e4b](https://github.com/tstapler/stelekit/commit/28b0e4b86241e49a48e0721014f58825b0b4e33d))
* **llm:** ProjectAnalysisService + golden prompt + read-only answer (home-sketch 5.6b) ([#596](https://github.com/tstapler/stelekit/issues/596)) ([05df58c](https://github.com/tstapler/stelekit/commit/05df58cf289e575b9dea093f07b830020236f2b4))
* **platform:** AtomicFileWriter shared by owned-file writes (sketch story 2.0) ([#575](https://github.com/tstapler/stelekit/issues/575)) ([91c1751](https://github.com/tstapler/stelekit/commit/91c175107b31ce718cb884671b9aae2cc75fabab))
* **projectbridge:** minimal YAML parser and dimension extractor (home-sketch 5.3) ([#586](https://github.com/tstapler/stelekit/issues/586)) ([efa48c5](https://github.com/tstapler/stelekit/commit/efa48c5292bd50bcf9d5f69da62807810c471839))
* **projectbridge:** prose and count extractors (home-sketch 5.3b) ([#597](https://github.com/tstapler/stelekit/issues/597)) ([65c2d95](https://github.com/tstapler/stelekit/commit/65c2d95f537c4c288ff6bbbe3f870189dae8fa7e))
* **projectbridge:** table extractor over the AST (home-sketch 5.2) ([#583](https://github.com/tstapler/stelekit/issues/583)) ([7ce3f78](https://github.com/tstapler/stelekit/commit/7ce3f783d75db4c1cc3f22729f9feade209d4645))
* **sketch:** editor stories 3.2-3.4 (history, ViewModel, route, SketchCanvas) ([#593](https://github.com/tstapler/stelekit/issues/593)) ([310a4b2](https://github.com/tstapler/stelekit/commit/310a4b26a8dc9b0fce766bfa4cc3855a90e7db66))
* **sketchimport:** drawing import flow and manual tagging UI (home-sketch 4.4) ([#600](https://github.com/tstapler/stelekit/issues/600)) ([3a7e6b2](https://github.com/tstapler/stelekit/commit/3a7e6b2590a07f58a68c791b9f4bb1a713ef1e6f))
* **sketchimport:** label-to-dimension binding (home-sketch 4.3) ([#594](https://github.com/tstapler/stelekit/issues/594)) ([08897a7](https://github.com/tstapler/stelekit/commit/08897a7e391a8bee5f08a3516a73bc1a0c75bb21))
* **sketchimport:** SVG geometry extractor (home-sketch 4.8) ([#598](https://github.com/tstapler/stelekit/issues/598)) ([457c4aa](https://github.com/tstapler/stelekit/commit/457c4aa35055a131660838cabb81dbfa9ec3d41f))
* **sketchimport:** SVG subset reader + transform/calibration (home-sketch 4.1b, 4.2) ([#585](https://github.com/tstapler/stelekit/issues/585)) ([ae369d2](https://github.com/tstapler/stelekit/commit/ae369d265616638ab446add208ac0b2eecc7ca90))
* **sketch:** PlacementController + non-drag placement a11y (home-sketch 3.0, 3.6) ([#620](https://github.com/tstapler/stelekit/issues/620)) ([10a4a17](https://github.com/tstapler/stelekit/commit/10a4a176d3a5fe4346727eb066f6a3e3483a02fb))
* **sketch:** PNG sheets via Calibration (home-sketch 4.5) ([#615](https://github.com/tstapler/stelekit/issues/615)) ([aae2d57](https://github.com/tstapler/stelekit/commit/aae2d57555ac530492582be19ae0b38ba972b8cf))
* **sketch:** repositories, write stubs, query-plan audit (2.2, 2.3) ([#584](https://github.com/tstapler/stelekit/issues/584)) ([e3b231e](https://github.com/tstapler/stelekit/commit/e3b231e37d12868ebe9c8216d58f97b5098956ef))
* **sketch:** scene model, view transform and snap engine (home-sketch 3.1) ([#587](https://github.com/tstapler/stelekit/issues/587)) ([b3af57d](https://github.com/tstapler/stelekit/commit/b3af57d875bf8e6a48b83dc35516c69696f2008a))
* **sketch:** sketch schema, migration, generated sources (story 2.1) ([#578](https://github.com/tstapler/stelekit/issues/578)) ([5e510f3](https://github.com/tstapler/stelekit/commit/5e510f33954e3338d82e43f92fcb360fb412622a))
* **sketch:** SVG + CSV export (home-sketch 3.7) ([#614](https://github.com/tstapler/stelekit/issues/614)) ([404f169](https://github.com/tstapler/stelekit/commit/404f169d1c05229dc215d7f7b43fd2d444304f5b))
* **sketch:** typed dimensions, zones, layers, sheet scale and view direction (home-sketch 3.5) ([#606](https://github.com/tstapler/stelekit/issues/606)) ([2f2dd81](https://github.com/tstapler/stelekit/commit/2f2dd81a3d2c360bbd7444e8d03061b45b3efaaf))
* **units,fusion:** length parser, solver, registry and fusion engine (sketch slice SL-A/SL-B: 1.2, 1.3, 1.7, 1.4) ([#576](https://github.com/tstapler/stelekit/issues/576)) ([2a70964](https://github.com/tstapler/stelekit/commit/2a7096418e282ad11ff4ac6094c1e752b8ffd3c9))
* **units:** exact Rational/Inches types and domain-layer audit (sketch story 1.1) ([#570](https://github.com/tstapler/stelekit/issues/570)) ([021e1b4](https://github.com/tstapler/stelekit/commit/021e1b46caf4db0e74633aa078807a6c8bb675b1))


### Bug Fixes

* **annotate:** escape image annotation tags + carry-over audit (home-sketch 6.0, 6.1) ([#567](https://github.com/tstapler/stelekit/issues/567)) ([22eb545](https://github.com/tstapler/stelekit/commit/22eb54582668bfc243a7de8714f63b1a4a03dd04))
* **annotate:** loupe narrow-canvas crash + undo semantics (6.3, 6.4a) ([#602](https://github.com/tstapler/stelekit/issues/602)) ([ee72ed6](https://github.com/tstapler/stelekit/commit/ee72ed6a9fdf6b71c10555f7268366d3ebeefeb5))
* **git:** make EditLock.isEditing synchronous (ScheduledSyncStackE2ETest flake) ([#607](https://github.com/tstapler/stelekit/issues/607)) ([c6e3031](https://github.com/tstapler/stelekit/commit/c6e3031f443cc32c650a5aae91797be5dccd6c21))
* **merge:** ref fixpoint with no solution made merge refuse the page ([#626](https://github.com/tstapler/stelekit/issues/626)) ([3c138f7](https://github.com/tstapler/stelekit/commit/3c138f72abb5cf22475ed1b73ab39952451d2653))
* **qr:** subscribe to coordinator events before start (QrDecodeViewModelTest flake) ([#619](https://github.com/tstapler/stelekit/issues/619)) ([6c53c7b](https://github.com/tstapler/stelekit/commit/6c53c7be137cce3f511cfa53367d4a8d9fffaf7b))
* **sync:** zero poll interval must not start a loop; make PostSync LFS test wait for sync ([#591](https://github.com/tstapler/stelekit/issues/591)) ([7b6a356](https://github.com/tstapler/stelekit/commit/7b6a356bc65ec3ab46152211d47a36d2d022750a))

## [0.107.0](https://github.com/tstapler/stelekit/compare/v0.106.2...v0.107.0) (2026-11-09)


### Features

* **annotate:** diagnostics-first PR-0 (exit records, crash guard, sampler, post-kill banner) ([#562](https://github.com/tstapler/stelekit/issues/562)) ([641a546](https://github.com/tstapler/stelekit/commit/641a546909131a48d75f3e03819c7dd0b0bcadd4))


### Bug Fixes

* **annotate:** loupe centre now shows the point under the finger ([#560](https://github.com/tstapler/stelekit/issues/560)) ([2dc338e](https://github.com/tstapler/stelekit/commit/2dc338ec608e4c594574cb0b9073e2eb959cccf8))

## [0.106.2](https://github.com/tstapler/stelekit/compare/v0.106.1...v0.106.2) (2026-11-06)


### Bug Fixes

* **annotate:** real px size, loupe-aligned placement, select and move ([#558](https://github.com/tstapler/stelekit/issues/558)) ([2edea3e](https://github.com/tstapler/stelekit/commit/2edea3e2f0d9ca8df86184fa5fdb3c65ab756ae5))

## [0.106.1](https://github.com/tstapler/stelekit/compare/v0.106.0...v0.106.1) (2026-11-05)


### Bug Fixes

* **annotate:** loupe inner image clamped to loupe size, crosshair misaligned with placed point ([#556](https://github.com/tstapler/stelekit/issues/556)) ([0be6a65](https://github.com/tstapler/stelekit/commit/0be6a65081e57ecd3411437f44f64a7e0bc61ff5))

## [0.106.0](https://github.com/tstapler/stelekit/compare/v0.105.0...v0.106.0) (2026-11-04)


### Features

* **jobs,lfs:** cancel manual sync, clone percent, LFS downloads as jobs with size cap ([#532](https://github.com/tstapler/stelekit/issues/532)) ([667f4f5](https://github.com/tstapler/stelekit/commit/667f4f538cd1c8782c5524f850bd7f0fc3dcaae8))

## [0.105.0](https://github.com/tstapler/stelekit/compare/v0.104.0...v0.105.0) (2026-11-02)


### Features

* **assets:** Delete AI descriptions in cloud settings (UW-100) ([#546](https://github.com/tstapler/stelekit/issues/546)) ([3c62ac4](https://github.com/tstapler/stelekit/commit/3c62ac4dd629a286b4e3be0cc42fab0e7329c4ef))

## [0.104.0](https://github.com/tstapler/stelekit/compare/v0.103.0...v0.104.0) (2026-11-02)


### Features

* **assets:** cloud consent UI, IncludeExisting backfill, network gate, CloudVision removal (U11 part 2) ([#544](https://github.com/tstapler/stelekit/issues/544)) ([44bb0ab](https://github.com/tstapler/stelekit/commit/44bb0ab749a0cf15d24b9439de1e1972740a286b))
* **sync:** sync status sheet, notification toggle, Android abort preservation ([#550](https://github.com/tstapler/stelekit/issues/550)) ([6d3acdd](https://github.com/tstapler/stelekit/commit/6d3acdde64c01aaa05ab7ef414c9e76139eb190b))

## [0.103.0](https://github.com/tstapler/stelekit/compare/v0.102.0...v0.103.0) (2026-11-02)


### Features

* **git:** cold fetch runner, staleness chip/banner/notifier, abort edit preservation ([#548](https://github.com/tstapler/stelekit/issues/548)) ([70a3db9](https://github.com/tstapler/stelekit/commit/70a3db962b6610bd793fa92ad4c47eeffe85f157))

## [0.102.0](https://github.com/tstapler/stelekit/compare/v0.101.0...v0.102.0) (2026-11-02)


### Features

* **git:** scheduled ticks run the full policy-gated sync (U16 / Story 2.4; stacked on [#538](https://github.com/tstapler/stelekit/issues/538)) ([#540](https://github.com/tstapler/stelekit/issues/540)) ([c87ae4a](https://github.com/tstapler/stelekit/commit/c87ae4af9676af2037f4980b90e669370083910a))
* **sync:** sync safety follow-ups to scheduled sync ([#547](https://github.com/tstapler/stelekit/issues/547)) ([6a9d105](https://github.com/tstapler/stelekit/commit/6a9d10597aa864bd48209b2dcfbaa840b5f6e1f7))

## [0.101.0](https://github.com/tstapler/stelekit/compare/v0.100.0...v0.101.0) (2026-11-02)


### Features

* **assets:** cloud Claude with consent gate and egress audit (U11) ([#543](https://github.com/tstapler/stelekit/issues/543)) ([7f35fb2](https://github.com/tstapler/stelekit/commit/7f35fb2d98333666eb6685a5aca68bdd36202119))
* **assets:** per-plugin Settings &gt; Plugins UI, Assets search and PluginHost removal (U10) ([#534](https://github.com/tstapler/stelekit/issues/534)) ([28740f8](https://github.com/tstapler/stelekit/commit/28740f83c74790dcacea754fcfd1a977ca9d6185))
* **git:** sync guards and first-sync preview (dev plan PR-A1; unblocks U16) ([#537](https://github.com/tstapler/stelekit/issues/537)) ([5db7a28](https://github.com/tstapler/stelekit/commit/5db7a282807f0eea93aa2f8cc56625fa6c6704bd))


### Bug Fixes

* **capture:** never auto-link inside URLs; tag URL-only matches; repair corrupted links ([#533](https://github.com/tstapler/stelekit/issues/533)) ([e7dbc71](https://github.com/tstapler/stelekit/commit/e7dbc71a91ce9bc0d41b4855b8164f48c10e5b43))

## [0.100.0](https://github.com/tstapler/stelekit/compare/v0.99.2...v0.100.0) (2026-10-29)


### Features

* **assets:** OCR port and on-device plugins via PlatformCaps (U9, off by default) ([#523](https://github.com/tstapler/stelekit/issues/523)) ([963f335](https://github.com/tstapler/stelekit/commit/963f3351a99e48e4b18f78084f19710137bde883))
* **assets:** PlatformCaps, defaultAssetPlugins, per-plugin keys (U8d, Tasks 5.2a+5.2d) ([#518](https://github.com/tstapler/stelekit/issues/518)) ([555929d](https://github.com/tstapler/stelekit/commit/555929de393f774b7ca0774943e935687ff89956))
* **assets:** wire asset indexing and moves (U7, hidden in release) ([#511](https://github.com/tstapler/stelekit/issues/511)) ([cc48957](https://github.com/tstapler/stelekit/commit/cc489572af41acb537fcb902711a9bb48b0d920d))
* **console:** developer console core behind developer mode (U3, stacked on [#506](https://github.com/tstapler/stelekit/issues/506)) ([#508](https://github.com/tstapler/stelekit/issues/508)) ([81bbdb7](https://github.com/tstapler/stelekit/commit/81bbdb794eb0a4aeeb426cfd0e99c22af12456ba))
* **console:** guarded sql! writes with automatic backup (U5) ([#519](https://github.com/tstapler/stelekit/issues/519)) ([214ee2a](https://github.com/tstapler/stelekit/commit/214ee2a1798e9d4d4a161b7edbafd62d47ccc9e7))
* **console:** read-only sql command (Story 3.2, U4) ([#510](https://github.com/tstapler/stelekit/issues/510)) ([fbbf174](https://github.com/tstapler/stelekit/commit/fbbf1745f2d38a68262b50bc2606f406ae693bc1))
* **console:** sql result grid, CSV export and EXPLAIN chip (U4b) ([#525](https://github.com/tstapler/stelekit/issues/525)) ([8a58e69](https://github.com/tstapler/stelekit/commit/8a58e69b936268225f48016a3412b4a8ef8b3a58))
* **console:** verified restore from console backups (U6) ([#522](https://github.com/tstapler/stelekit/issues/522)) ([d372d2e](https://github.com/tstapler/stelekit/commit/d372d2ea1c25b7f1e2bf5feb384d79f0800acf23))
* **coverage:** tiers file, first coverage map, metric-1 summary line (U17) ([#524](https://github.com/tstapler/stelekit/issues/524)) ([fc673f9](https://github.com/tstapler/stelekit/commit/fc673f9999e48248a9dacdbcea424a57216f3f53))
* **google:** wire Photos picker, Drive export and Drive browser (U13, hidden in release) ([#520](https://github.com/tstapler/stelekit/issues/520)) ([1a9ce1a](https://github.com/tstapler/stelekit/commit/1a9ce1ad563835cc793eedbff8108a5ac39c2e64))
* **sync:** scheduled sync wiring (U2, stacked on [#506](https://github.com/tstapler/stelekit/issues/506)) ([#512](https://github.com/tstapler/stelekit/issues/512)) ([8d7c27e](https://github.com/tstapler/stelekit/commit/8d7c27eeb6e57bc619abb1e4d55fe8d06d7f879d))
* **wiring:** U12 small wirings (Epic 7, stacked on [#506](https://github.com/tstapler/stelekit/issues/506)) ([#507](https://github.com/tstapler/stelekit/issues/507)) ([7d29e1c](https://github.com/tstapler/stelekit/commit/7d29e1c719acca9c07a03e1c63efb41e5393dc62))


### Bug Fixes

* **assets:** drain terminal-state fix, progress, crash-loop breaker, 512 MB heap gate (U8 gate) ([#521](https://github.com/tstapler/stelekit/issues/521)) ([d7f2f96](https://github.com/tstapler/stelekit/commit/d7f2f96c84644c58579c1ac55b68cd22708156fe))

## [0.99.2](https://github.com/tstapler/stelekit/compare/v0.99.1...v0.99.2) (2026-10-28)


### Bug Fixes

* stop parsing binary files as pages, keep cache on failed count, dispose superseded loaders ([#501](https://github.com/tstapler/stelekit/issues/501)) ([b58337a](https://github.com/tstapler/stelekit/commit/b58337a69ae8b16ddf3ab1656ea1f45eed2c7f0d))
* **ui:** sync block cursor after programmatic link insertion ([#502](https://github.com/tstapler/stelekit/issues/502)) ([6228676](https://github.com/tstapler/stelekit/commit/622867638fcb88071151beebc27afd356374960a))

## [0.99.1](https://github.com/tstapler/stelekit/compare/v0.99.0...v0.99.1) (2026-10-27)


### Bug Fixes

* clear blocks leaf-first and before pages so the cache wipe is ~6x faster ([#499](https://github.com/tstapler/stelekit/issues/499)) ([8379630](https://github.com/tstapler/stelekit/commit/8379630ce98d328efd9d8566f954e146559e7507))

## [0.99.0](https://github.com/tstapler/stelekit/compare/v0.98.1...v0.99.0) (2026-10-26)


### Features

* make a slow cache wipe visible and log the SQLite state that decides its cost ([#497](https://github.com/tstapler/stelekit/issues/497)) ([3b7515b](https://github.com/tstapler/stelekit/commit/3b7515b4e085b8fab5cc779ae150f397a6e08f28))


### Bug Fixes

* **ci:** stop Bazel Android build from killing the runner ([#495](https://github.com/tstapler/stelekit/issues/495)) ([82afcfd](https://github.com/tstapler/stelekit/commit/82afcfdcfe7e6dcaee88db7314217176fc7cfe44))
* graph detection can no longer leak an uncaught exception into other tests ([#493](https://github.com/tstapler/stelekit/issues/493)) ([95cc735](https://github.com/tstapler/stelekit/commit/95cc735d2e505f4114dd7a658c2b844c49335125))

## [0.98.1](https://github.com/tstapler/stelekit/compare/v0.98.0...v0.98.1) (2026-10-25)


### Bug Fixes

* a launch no longer wipes the page cache by starting on the repo root ([#492](https://github.com/tstapler/stelekit/issues/492)) ([ba884bd](https://github.com/tstapler/stelekit/commit/ba884bd1d8129ac9623db590cabee6f0c8b37910))
* **assets:** load asset browser images from thumbnail/display tiers ([#490](https://github.com/tstapler/stelekit/issues/490)) ([046fafe](https://github.com/tstapler/stelekit/commit/046fafe121642008e2ac1a3e9e67a23550164008))
* shared database directory creation no longer races across processes ([#488](https://github.com/tstapler/stelekit/issues/488)) ([54b5978](https://github.com/tstapler/stelekit/commit/54b5978e3b6b64d367749c1eb7e601813a39739c))

## [0.98.0](https://github.com/tstapler/stelekit/compare/v0.97.1...v0.98.0) (2026-10-22)


### Features

* **images:** thumbnail/display derivatives + tiered image loading ([#481](https://github.com/tstapler/stelekit/issues/481)) ([909acc0](https://github.com/tstapler/stelekit/commit/909acc09797fe44321521211e931b3cb95e661e3))
* merge anyway for misplaced pages the automatic merge refuses ([#478](https://github.com/tstapler/stelekit/issues/478)) ([670f2fe](https://github.com/tstapler/stelekit/commit/670f2fe769803143c54fbad8fb0e6f379c4e75b0))


### Bug Fixes

* **android:** bound image memory across capture, annotation and Coil caches ([#480](https://github.com/tstapler/stelekit/issues/480)) ([f686228](https://github.com/tstapler/stelekit/commit/f68622851c71c8c6396a32de5e4683175d9d3c8e))

## [0.97.1](https://github.com/tstapler/stelekit/compare/v0.97.0...v0.97.1) (2026-10-20)


### Bug Fixes

* merge misplaced pages as block trees so shared parents combine instead of being refused or misfiled ([#475](https://github.com/tstapler/stelekit/issues/475)) ([7ad5e52](https://github.com/tstapler/stelekit/commit/7ad5e5261273aa8f09bc919e7c140f432be36888))
* **search:** treat literal parentheses as FTS token boundaries ([#466](https://github.com/tstapler/stelekit/issues/466)) ([6748876](https://github.com/tstapler/stelekit/commit/67488765e4de052018e0e2aa4bf7bfc72b5c5af9))
* write block sidecar positions as quoted strings so read can parse them ([#470](https://github.com/tstapler/stelekit/issues/470)) ([3988d53](https://github.com/tstapler/stelekit/commit/3988d53f9145384af3e6403537e15a1dcc43a5c8))

## [0.97.0](https://github.com/tstapler/stelekit/compare/v0.96.1...v0.97.0) (2026-10-17)


### Features

* three-way merge misplaced pages, and let the user review notes outside the notes folder ([#440](https://github.com/tstapler/stelekit/issues/440)) ([2ee4550](https://github.com/tstapler/stelekit/commit/2ee455090e9c71161cc71feff39396af7f7b54ef))

## [0.96.1](https://github.com/tstapler/stelekit/compare/v0.96.0...v0.96.1) (2026-10-17)


### Bug Fixes

* **capture:** write shares under the wiki subdir, repair misplaced files, gate GraphInfo.path ([#437](https://github.com/tstapler/stelekit/issues/437)) ([227f1ef](https://github.com/tstapler/stelekit/commit/227f1efbedb43621f10a5de23c93ea95972fc8c3))

## [0.96.0](https://github.com/tstapler/stelekit/compare/v0.95.2...v0.96.0) (2026-10-16)


### Features

* **share:** opt-in stripping of ad-tracking query params on export ([#435](https://github.com/tstapler/stelekit/issues/435)) ([c176f5f](https://github.com/tstapler/stelekit/commit/c176f5f60126851d97941bb987b295d38ac487cb))


### Bug Fixes

* **stats:** collect web library stats through effective graph filesystem ([#431](https://github.com/tstapler/stelekit/issues/431)) ([20c8a5c](https://github.com/tstapler/stelekit/commit/20c8a5c1922584b15c7d31909a7a946517824cfb))

## [0.95.2](https://github.com/tstapler/stelekit/compare/v0.95.1...v0.95.2) (2026-10-14)


### Bug Fixes

* **assets:** Assets screen crashed on every open; persist Android logs across crashes ([#423](https://github.com/tstapler/stelekit/issues/423)) ([a53809c](https://github.com/tstapler/stelekit/commit/a53809c3749c0f33a6654c2ccc35a543aebf9758))

## [0.95.1](https://github.com/tstapler/stelekit/compare/v0.95.0...v0.95.1) (2026-10-13)


### Bug Fixes

* **git:** refuse to commit files that still contain conflict markers ([#422](https://github.com/tstapler/stelekit/issues/422)) ([545ebc9](https://github.com/tstapler/stelekit/commit/545ebc9b7650778943f403ec237d2dbc7eee9031))
* **outliner:** scope every left_uuid sibling lookup to its parent ([#418](https://github.com/tstapler/stelekit/issues/418)) ([932bad7](https://github.com/tstapler/stelekit/commit/932bad7ad276b835e709871dd52d867e801c03fc))
* **ui:** scale headings to body text, fix capture race, add component screenshot gallery ([#404](https://github.com/tstapler/stelekit/issues/404)) ([8458248](https://github.com/tstapler/stelekit/commit/84582488dfe0910f2c69f0c5159e6361301173b0))

## [0.95.0](https://github.com/tstapler/stelekit/compare/v0.94.0...v0.95.0) (2026-10-13)


### Features

* **git:** honor .gitattributes merge drivers; resolve conflicts block by block ([#402](https://github.com/tstapler/stelekit/issues/402)) ([c0839b8](https://github.com/tstapler/stelekit/commit/c0839b88553d825d1a57cd95342cbea8e66a8465))
* **lfs:** commit guard that holds back raw LFS-tracked files ([#417](https://github.com/tstapler/stelekit/issues/417)) ([807db84](https://github.com/tstapler/stelekit/commit/807db84648b2c9298cee826a8a2d4d34681042cc))
* MCP server for LLM-driven search/management of the SteleKit graph ([#403](https://github.com/tstapler/stelekit/issues/403)) ([a3fc3ec](https://github.com/tstapler/stelekit/commit/a3fc3ecf08b548004bdfa1cc7fa17c54c6f2696f))


### Bug Fixes

* **ui:** wrap search filter chips, keep Add provider visible, align storage-move cards ([#414](https://github.com/tstapler/stelekit/issues/414)) ([eabd56f](https://github.com/tstapler/stelekit/commit/eabd56ff247481eded2020a15ba4275a9761751d))

## [0.94.0](https://github.com/tstapler/stelekit/compare/v0.93.0...v0.94.0) (2026-10-11)


### Features

* execute {{query}} blocks as live, auto-updating results ([#398](https://github.com/tstapler/stelekit/issues/398)) ([4420be4](https://github.com/tstapler/stelekit/commit/4420be47c6d166b79a9e472af9631a77d6f74741))


### Bug Fixes

* **git:** fail loudly on missing remote branch, detect default branch, add repair flow ([#400](https://github.com/tstapler/stelekit/issues/400)) ([9b9cde9](https://github.com/tstapler/stelekit/commit/9b9cde91fa91396454381f33e9b73affa4341551))

## [0.93.0](https://github.com/tstapler/stelekit/compare/v0.92.1...v0.93.0) (2026-10-10)


### Features

* cross-graph page copy (block-level merge) and share-target graph selection ([#397](https://github.com/tstapler/stelekit/issues/397)) ([548c6d5](https://github.com/tstapler/stelekit/commit/548c6d54ea446af47edcaa19095bafb7e1598078))
* **db:** GraphWriteLock seam in switchGraph (cross-graph copy, part 1) ([#395](https://github.com/tstapler/stelekit/issues/395)) ([a5dffe7](https://github.com/tstapler/stelekit/commit/a5dffe751632dc882a1fa1dd551e1b7b42c617d9))
* **merge:** Phase 0 spikes + parser round-trip fixes (cross-graph copy/share) ([#393](https://github.com/tstapler/stelekit/issues/393)) ([114cbf8](https://github.com/tstapler/stelekit/commit/114cbf8c94b78078276d4a02c111f55e433b4c1d))

## [0.92.1](https://github.com/tstapler/stelekit/compare/v0.92.0...v0.92.1) (2026-10-08)


### Bug Fixes

* **tags:** show existing-page matches with Link all, tolerate messy LLM output ([#389](https://github.com/tstapler/stelekit/issues/389)) ([b6ebf98](https://github.com/tstapler/stelekit/commit/b6ebf986acc198e55364b42ff3b40a39b9aab3be))

## [0.92.0](https://github.com/tstapler/stelekit/compare/v0.91.0...v0.92.0) (2026-10-08)


### Features

* **git:** resilient clone/fetch/push for large repos (retry, resume, background) ([#386](https://github.com/tstapler/stelekit/issues/386)) ([6d630d7](https://github.com/tstapler/stelekit/commit/6d630d7c4e6f4e5285c865869a7ce09a86432eac))


### Bug Fixes

* **graphs:** load the active graph's own notes folder on switch ([#388](https://github.com/tstapler/stelekit/issues/388)) ([a7a0ec5](https://github.com/tstapler/stelekit/commit/a7a0ec51b78a66a41039f94ae2c547b580172050))
* **ui:** remove unused imports and dead helpers in App.kt ([b3051f0](https://github.com/tstapler/stelekit/commit/b3051f034d09ced36db8ac6be81537deb848c193))

## [0.91.0](https://github.com/tstapler/stelekit/compare/v0.90.0...v0.91.0) (2026-10-05)


### Features

* **wiki-subdir:** resolve effective graph path and add notes subdirectory to edit graph ([#384](https://github.com/tstapler/stelekit/issues/384)) ([aeb2f1c](https://github.com/tstapler/stelekit/commit/aeb2f1ce4e6f3c099654e71a2e145b00576899f8))


### Bug Fixes

* **wiki-subdir:** address Copilot review feedback on path resolution and validation ([a3911b9](https://github.com/tstapler/stelekit/commit/a3911b9776925694e188bfbe65bb244ec6ee29b9))

## [0.90.0](https://github.com/tstapler/stelekit/compare/v0.89.0...v0.90.0) (2026-10-04)


### Features

* **ui:** add wiki subdirectory candidate detection and resolution banner ([#382](https://github.com/tstapler/stelekit/issues/382)) ([5c15607](https://github.com/tstapler/stelekit/commit/5c1560721948e87638973e4799b5670677605c61))

## [0.89.0](https://github.com/tstapler/stelekit/compare/v0.88.4...v0.89.0) (2026-10-01)


### Features

* **logs:** save logs to Downloads and add graph diagnostics report ([#376](https://github.com/tstapler/stelekit/issues/376)) ([c8cf89a](https://github.com/tstapler/stelekit/commit/c8cf89ac4ded0487037ce84a3ce4b7e8916ebd7d))

## [0.88.4](https://github.com/tstapler/stelekit/compare/v0.88.3...v0.88.4) (2026-10-01)


### Bug Fixes

* **ui:** loading-screen debug button safe-area + GraphContent shell extraction ([#367](https://github.com/tstapler/stelekit/issues/367)) ([e45ed72](https://github.com/tstapler/stelekit/commit/e45ed726774026275ea0ae1e4b020fab25c356ea))

## [0.88.3](https://github.com/tstapler/stelekit/compare/v0.88.2...v0.88.3) (2026-09-29)


### Bug Fixes

* **bazel:** bump rules_android 0.7.1 -&gt; 0.7.3 to fix broken dex-extension fetch ([#365](https://github.com/tstapler/stelekit/issues/365)) ([68dd481](https://github.com/tstapler/stelekit/commit/68dd4814647506db90f7fc87d4938108c1f992ee))
* **ui:** Settings/Performance/Logs access during pre-repos loading + App.kt decomposition ([#363](https://github.com/tstapler/stelekit/issues/363)) ([cb93e67](https://github.com/tstapler/stelekit/commit/cb93e67f19166917771454191caa89a1a12c9ecf))
* **ui:** stop stuck Shift flag from turning clicks into range-selects ([#364](https://github.com/tstapler/stelekit/issues/364)) ([d0209c9](https://github.com/tstapler/stelekit/commit/d0209c90d440c68afdf2b287b13d0aa552759e32))
* **wasm:** drag-and-drop image attachment for web target ([#361](https://github.com/tstapler/stelekit/issues/361)) ([e3c6e77](https://github.com/tstapler/stelekit/commit/e3c6e778aa8329956a6e2c0e4bc3b4fffd31ab55))

## [0.88.2](https://github.com/tstapler/stelekit/compare/v0.88.1...v0.88.2) (2026-09-28)


### Bug Fixes

* **ui-state:** don't drop pushed block writes on cache miss ([#359](https://github.com/tstapler/stelekit/issues/359)) ([4a3a96f](https://github.com/tstapler/stelekit/commit/4a3a96f00b1ecaa1baf8e12ac4fdcfe1f37eb661))

## [0.88.1](https://github.com/tstapler/stelekit/compare/v0.88.0...v0.88.1) (2026-09-26)


### Bug Fixes

* **db:** fix flaky DemoGraphPersistenceTest, consolidate GraphManager registry atomicity ([#358](https://github.com/tstapler/stelekit/issues/358)) ([5221abd](https://github.com/tstapler/stelekit/commit/5221abd1f734b04969e56ba8d8085cb291c9f240))
* **ui:** compare disk-conflict blocks against their matched excerpt, not the whole file ([#356](https://github.com/tstapler/stelekit/issues/356)) ([b357cf4](https://github.com/tstapler/stelekit/commit/b357cf426eafcb48bd9f4638482f2c3551fa87ef))

## [0.88.0](https://github.com/tstapler/stelekit/compare/v0.87.2...v0.88.0) (2026-09-24)


### Features

* **git-setup:** remember recent repos, clarify app-storage-vs-custom-folder choice ([#354](https://github.com/tstapler/stelekit/issues/354)) ([14738a5](https://github.com/tstapler/stelekit/commit/14738a559668e1ad435bd4672a757f1dcf924d94))

## [0.87.2](https://github.com/tstapler/stelekit/compare/v0.87.1...v0.87.2) (2026-09-24)


### Bug Fixes

* **git-setup:** "Test connection" always failed for a new clone ([#351](https://github.com/tstapler/stelekit/issues/351)) ([13519d1](https://github.com/tstapler/stelekit/commit/13519d145f51e1fca7469796467a18421200ff6b))
* **wasm:** implement real Canvas-2D JPEG encoder for annotation export ([#350](https://github.com/tstapler/stelekit/issues/350)) ([cb7edec](https://github.com/tstapler/stelekit/commit/cb7edec2e6dd5d11bfd5889f0ca2c6cac70bc2eb))
* **wasm:** real encrypted CredentialStore actual on web ([#348](https://github.com/tstapler/stelekit/issues/348)) ([926b097](https://github.com/tstapler/stelekit/commit/926b097aab3e96df9a81c884140c5dcd551e9275))

## [0.87.1](https://github.com/tstapler/stelekit/compare/v0.87.0...v0.87.1) (2026-09-22)


### Bug Fixes

* **android:** declare ACCESS_LOCAL_NETWORK explicitly ([d37a21d](https://github.com/tstapler/stelekit/commit/d37a21d2853c5ea7cedc567ef53c1782fd062cac))

## [0.87.0](https://github.com/tstapler/stelekit/compare/v0.86.2...v0.87.0) (2026-09-22)


### Features

* **graphs:** app-storage clone default, name/description, new-graph flow ([ceaa2fa](https://github.com/tstapler/stelekit/commit/ceaa2fa465819d86af746503a80ce87365d498ab))

## [0.86.2](https://github.com/tstapler/stelekit/compare/v0.86.1...v0.86.2) (2026-09-21)


### Bug Fixes

* **android:** init NetworkMonitor, add network permissions, route logs to in-app viewer ([#343](https://github.com/tstapler/stelekit/issues/343)) ([fbfef9a](https://github.com/tstapler/stelekit/commit/fbfef9a70b4ac1eea45fc216a5f650c90d2d0983))

## [0.86.1](https://github.com/tstapler/stelekit/compare/v0.86.0...v0.86.1) (2026-09-21)


### Bug Fixes

* **bazel:** include PlatformLock in mermaid module filegroups ([4652092](https://github.com/tstapler/stelekit/commit/46520924282d7e8a87fe6b4887822968ed2bccc2))
* **bazel:** move PlatformLock actual out of monolith srcs ([8a0b48d](https://github.com/tstapler/stelekit/commit/8a0b48daeb74e9a94919534c3700ba506c2f418a))
* **bazel:** run mermaid tests exclusively to avoid suite contention ([8568aab](https://github.com/tstapler/stelekit/commit/8568aabf92e900d2ed446b5fc14635380250dcd5))
* **bazel:** widen PlatformLock visibility for mermaid module split ([cbdf671](https://github.com/tstapler/stelekit/commit/cbdf671e89f0d512bc5c36c9db9a4baee5bc4841))
* **ci:** fail Bazel steps on build/test failure; drop PlatformLock from platform_core_srcs ([26a999a](https://github.com/tstapler/stelekit/commit/26a999aa0576ce27d95dedbb92e1b6d4ba88d5a6))
* **mermaid:** cold-start render budget from measured latency; Maven Central mirror first ([177dc6f](https://github.com/tstapler/stelekit/commit/177dc6fb73061f60c8c26428cae99c6aa560dccc))

## [0.86.0](https://github.com/tstapler/stelekit/compare/v0.85.4...v0.86.0) (2026-09-20)


### Features

* **desktop:** warm Mermaid GraalJS engine at app start ([3e4d41c](https://github.com/tstapler/stelekit/commit/3e4d41cc9025d1de6c456129c6db38135371a4ea))

## [0.85.4](https://github.com/tstapler/stelekit/compare/v0.85.3...v0.85.4) (2026-09-18)


### Bug Fixes

* **ci:** retry flaky real-engine mermaid test in JVM safety gate ([148e3f7](https://github.com/tstapler/stelekit/commit/148e3f70e139c4854fef1ff9254a239ad348be52))
* **test:** derisk real-GraalJS mermaid tests from CI CPU contention ([3ebb330](https://github.com/tstapler/stelekit/commit/3ebb3308b6fe2e2f8bad8962b4b4d57673d52f44))

## [0.85.3](https://github.com/tstapler/stelekit/compare/v0.85.2...v0.85.3) (2026-09-17)


### Bug Fixes

* **mermaid:** adapt JVM render timeout to observed latency ([#338](https://github.com/tstapler/stelekit/issues/338)) ([72333ea](https://github.com/tstapler/stelekit/commit/72333ea1d2ea049b04150d18c092cded9ff4e799))

## [0.85.2](https://github.com/tstapler/stelekit/compare/v0.85.1...v0.85.2) (2026-09-17)


### Bug Fixes

* **ci:** run release safety-gate's JVM tests via Bazel ([#336](https://github.com/tstapler/stelekit/issues/336)) ([efcf0d1](https://github.com/tstapler/stelekit/commit/efcf0d19f6551365ea0e306cab8831258f18ea09))

## [0.85.1](https://github.com/tstapler/stelekit/compare/v0.85.0...v0.85.1) (2026-09-17)


### Bug Fixes

* **ci:** add gradle-ci-memory to release safety-gate jobs ([#334](https://github.com/tstapler/stelekit/issues/334)) ([080b566](https://github.com/tstapler/stelekit/commit/080b56619d92cd741dc779a554bbc8c343d95e44))

## [0.85.0](https://github.com/tstapler/stelekit/compare/v0.84.1...v0.85.0) (2026-09-17)


### Features

* **mermaid:** render Mermaid diagrams in code blocks ([#331](https://github.com/tstapler/stelekit/issues/331)) ([5e0b634](https://github.com/tstapler/stelekit/commit/5e0b634dbeb867a729a8fd7be6acf575fdf1d131))


### Bug Fixes

* **ci:** split release safety-gate tests onto separate runners ([#332](https://github.com/tstapler/stelekit/issues/332)) ([6c782f7](https://github.com/tstapler/stelekit/commit/6c782f786a8d134edd0cc3990322e55ac1adc868))

## [0.84.1](https://github.com/tstapler/stelekit/compare/v0.84.0...v0.84.1) (2026-09-15)


### Bug Fixes

* **editor:** two Android cursor/edit-race bugs, plus test dedup ([#329](https://github.com/tstapler/stelekit/issues/329)) ([76999b8](https://github.com/tstapler/stelekit/commit/76999b87075aa5ca30fe01533853a2c772e6649a))

## [0.84.0](https://github.com/tstapler/stelekit/compare/v0.83.0...v0.84.0) (2026-09-15)


### Features

* app-owned storage picker + relocate/link between storage backends ([#327](https://github.com/tstapler/stelekit/issues/327)) ([6a3bbbf](https://github.com/tstapler/stelekit/commit/6a3bbbf0d19f0307b10f68ee69a9bb4b39c8eb8c))

## [0.83.0](https://github.com/tstapler/stelekit/compare/v0.82.0...v0.83.0) (2026-09-12)


### Features

* **capture:** desktop quick-capture hotkey popup ([#325](https://github.com/tstapler/stelekit/issues/325)) ([00d4cc6](https://github.com/tstapler/stelekit/commit/00d4cc6452a65aa92a45062915b9a0b053affb2c))
* **git:** show persistent dirty-count + last-synced status in sidebar ([ffea987](https://github.com/tstapler/stelekit/commit/ffea98777306eb651b2b1cf7640f8e9455b1b2ab))


### Bug Fixes

* **ui:** stop phantom conflict auto-resolve for underscore/encoded page titles ([#324](https://github.com/tstapler/stelekit/issues/324)) ([e087959](https://github.com/tstapler/stelekit/commit/e087959cb127b157872eec61d16df74b7f263e66))

## [0.82.0](https://github.com/tstapler/stelekit/compare/v0.81.2...v0.82.0) (2026-09-11)


### Features

* **transfer:** add cross-graph page/journal merge; fix git-config dead state ([b004635](https://github.com/tstapler/stelekit/commit/b004635f784ac9dd6f085f48c935a7319130572c))


### Bug Fixes

* **bazel:** make the last 7 businessTest classes pass under Bazel too ([39b5788](https://github.com/tstapler/stelekit/commit/39b5788d676bc857eaa244d93e63840bb2458622))

## [0.81.2](https://github.com/tstapler/stelekit/compare/v0.81.1...v0.81.2) (2026-09-10)


### Bug Fixes

* **ui:** stop false-positive conflict dialog for pages with no local edit ([#321](https://github.com/tstapler/stelekit/issues/321)) ([6e5b29d](https://github.com/tstapler/stelekit/commit/6e5b29d5a34f2512fcc5957233c593fde23521f5))

## [0.81.1](https://github.com/tstapler/stelekit/compare/v0.81.0...v0.81.1) (2026-09-09)


### Bug Fixes

* **db:** restore release pipeline by fixing QueryPlanAuditTest coverage gap ([#319](https://github.com/tstapler/stelekit/issues/319)) ([4348609](https://github.com/tstapler/stelekit/commit/4348609ab9ddf7cc76eb62fa3f6575b832128272))

## [0.81.0](https://github.com/tstapler/stelekit/compare/v0.80.0...v0.81.0) (2026-09-08)


### Features

* **scripts:** add cross-package internal-visibility audit + extraction-readiness aggregator ([#310](https://github.com/tstapler/stelekit/issues/310)) ([236ce9c](https://github.com/tstapler/stelekit/commit/236ce9c74efb2891226b514b176d34de21e2cc48))


### Bug Fixes

* **bazel:** address code-review findings on tools/bazel wrapper ([9afdc71](https://github.com/tstapler/stelekit/commit/9afdc711334f3e22833b57d4e846f14103493a17))
* **bazel:** replace flock with a non-fd lock; skip entirely on CI ([38575d2](https://github.com/tstapler/stelekit/commit/38575d221983b2e6e2563d7199205eac3a7f68c2))
* **bazel:** verify lock symlink identity, reclaim pre-existing non-symlinks ([a09d1ec](https://github.com/tstapler/stelekit/commit/a09d1ec7456adde6674433333709003b7517a2bb))
* **wasm:** stop PNG/non-page files from crashing host-directory sync; zero-graphs empty state ([#316](https://github.com/tstapler/stelekit/issues/316)) ([966162e](https://github.com/tstapler/stelekit/commit/966162e8b23aa3b06d890aa722df27b9f35381de))

## [0.80.0](https://github.com/tstapler/stelekit/compare/v0.79.0...v0.80.0) (2026-09-04)


### Features

* **ui:** add click-and-drag lasso-select for blocks ([#303](https://github.com/tstapler/stelekit/issues/303)) ([43bed73](https://github.com/tstapler/stelekit/commit/43bed738d28530bc53ba64a00b4723bbe63c2e30))


### Bug Fixes

* **git:** guide repo-root/wiki-subdir picking instead of failing cryptically ([#299](https://github.com/tstapler/stelekit/issues/299)) ([ddfb721](https://github.com/tstapler/stelekit/commit/ddfb721ee07fa073a7747aa6f3257995e5667071))

## [0.79.0](https://github.com/tstapler/stelekit/compare/v0.78.3...v0.79.0) (2026-09-03)


### Features

* **web:** show and re-link a graph's real host folder ([#300](https://github.com/tstapler/stelekit/issues/300)) ([da30a13](https://github.com/tstapler/stelekit/commit/da30a135c445cf1a0ecec01db650d41d6e837263))


### Bug Fixes

* **db:** re-root stale page file_path values after a graph path migration ([af8a271](https://github.com/tstapler/stelekit/commit/af8a271ccaae47cac95f40cec40c46e9ddbdffef))

## [0.78.3](https://github.com/tstapler/stelekit/compare/v0.78.2...v0.78.3) (2026-09-03)


### Bug Fixes

* **android:** real progress, cancel, and stall detection for depth-model download ([#295](https://github.com/tstapler/stelekit/issues/295)) ([5f523e0](https://github.com/tstapler/stelekit/commit/5f523e0939793bd330e14771adf320ac3e7a4e21))

## [0.78.2](https://github.com/tstapler/stelekit/compare/v0.78.1...v0.78.2) (2026-09-03)


### Bug Fixes

* **bazel:** pin org.eclipse.jgit.ssh.jsch to 7.3.0, matching JGit core ([651bc9f](https://github.com/tstapler/stelekit/commit/651bc9fadb08e7e1198a9c0501fe3f4be49f251d))
* **git:** set initial branch to main on repo init ([a1f1d02](https://github.com/tstapler/stelekit/commit/a1f1d02a1984883e9453f5d9cbc91090a5728179))
* **kmp:** GraphScopedSession migration for host-sync/PlatformFileSystem/GraphWriter ([#296](https://github.com/tstapler/stelekit/issues/296)) ([03e0340](https://github.com/tstapler/stelekit/commit/03e03405a20f12abd0af1c12a9945179e03b48e7))

## [0.78.1](https://github.com/tstapler/stelekit/compare/v0.78.0...v0.78.1) (2026-09-01)


### Bug Fixes

* **web:** follow GraphManager's active graph in host-directory sync ([#293](https://github.com/tstapler/stelekit/issues/293)) ([4157104](https://github.com/tstapler/stelekit/commit/4157104767a3b0d7b6c6da3c15521429ad47de3f))

## [0.78.0](https://github.com/tstapler/stelekit/compare/v0.77.0...v0.78.0) (2026-09-01)


### Features

* **git:** surface duplicate block::id warnings in conflict resolution ([97d0953](https://github.com/tstapler/stelekit/commit/97d095393de6d91a42075d9e3e2b845377b62a90))

## [0.77.0](https://github.com/tstapler/stelekit/compare/v0.76.0...v0.77.0) (2026-09-01)


### Features

* **android-git:** add GitShadowWorktree core and wire ensureFresh into AndroidGitRepository.openGit ([874e980](https://github.com/tstapler/stelekit/commit/874e9803380f76cd2d56734d840bfd6c96e006b7))
* **android-git:** remap shadow-tree paths to SAF-facing paths at the AndroidGitRepository boundary ([adc5880](https://github.com/tstapler/stelekit/commit/adc588022f83c903b9249ca96bd228203f588a88))
* **android-git:** shadow-to-SAF write-back queue and actor for merge/checkoutFile ([b06ec3f](https://github.com/tstapler/stelekit/commit/b06ec3f1c51a8afdb659fff139e1f84455d03c8a))
* **android-git:** time-based shadow-tree orphan sweep and pre-clone storage guard ([26075e2](https://github.com/tstapler/stelekit/commit/26075e22a7f1e79468dd7352cc566d5ca3bf2f46))
* **android-git:** wire real construction sites and cross-subsystem mutual exclusion ([7c87684](https://github.com/tstapler/stelekit/commit/7c87684095faeeff985c3a4de49b83d5458f3a99))
* **git:** block-aware three-way merge for markdown conflicts ([08aa852](https://github.com/tstapler/stelekit/commit/08aa8529503f46ec53694e5efa9d457d26451615))
* **git:** hunk-level merge conflict resolution ([26de2c9](https://github.com/tstapler/stelekit/commit/26de2c940f2bf7961e4c31d590e42cecaec6b935))
* **git:** real diff3 three-way merge, replacing two unsafe heuristics ([aa6383c](https://github.com/tstapler/stelekit/commit/aa6383c903efd1b921d500709400673e5ecd65bd))


### Bug Fixes

* **android-git:** markResolved pulls fresh SAF content before staging, abortMerge reconciles shadow to SAF ([abaaf4c](https://github.com/tstapler/stelekit/commit/abaaf4ce73ed79e5d10abda6c01af56232109bca))
* **android-git:** merge() must map shadow-relative paths, not repoRoot-prefixed ones ([6f1fcd3](https://github.com/tstapler/stelekit/commit/6f1fcd39f8bb4b79aee327598b3235a129709e84))
* **git:** abortMerge() uses ResetType.HARD — JGit never implemented MERGE/KEEP ([5f1b4cf](https://github.com/tstapler/stelekit/commit/5f1b4cfe5538ba218f540676a45b92ec73d75ce8))

## [0.76.0](https://github.com/tstapler/stelekit/compare/v0.75.0...v0.76.0) (2026-08-28)


### Features

* **capture:** auto-link + tag-suggest content captured via Android share sheet ([#288](https://github.com/tstapler/stelekit/issues/288)) ([4997932](https://github.com/tstapler/stelekit/commit/4997932445b407b5b0200d8c8675a57694ed0640))


### Bug Fixes

* **android:** close code-review gaps in whitespace normalization ([#281](https://github.com/tstapler/stelekit/issues/281)) ([06aa0ca](https://github.com/tstapler/stelekit/commit/06aa0ca709dcc6ab5deff72b541c8daca0347540))
* **ci:** cap Gradle/Kotlin heap for CI runners to stop intermittent OOMs ([#287](https://github.com/tstapler/stelekit/issues/287)) ([a4ea6a7](https://github.com/tstapler/stelekit/commit/a4ea6a7236029a37e46339e3ded3bd53bdac2609))
* **ci:** repair build-native-libs workflow (rules_rust platform + stale pinned Action SHAs) ([#279](https://github.com/tstapler/stelekit/issues/279)) ([e55da33](https://github.com/tstapler/stelekit/commit/e55da337fb553db98379b1fba26218f34f5317a8))
* **ci:** stop F-Droid repo fallback from reverting to stale manual builds ([0e1b341](https://github.com/tstapler/stelekit/commit/0e1b3419b9e21a2f8e39c2daaf1c2d458b4be2da))
* **git:** diagnose SAF git-sync failures and add log export ([d372e76](https://github.com/tstapler/stelekit/commit/d372e76b0e18f6646ffcee016e9aef0afd71a9c2))

## [0.75.0](https://github.com/tstapler/stelekit/compare/v0.74.0...v0.75.0) (2026-08-27)


### Features

* **git-sync:** reusable credentials, web wikiSubdir support, ephemeral web mode ([bce8825](https://github.com/tstapler/stelekit/commit/bce8825cd6c51fe9b5721a44654e27add668da0b))


### Bug Fixes

* **fdroid:** seed repo icon at the path fdroid update actually checks ([1bd4d2c](https://github.com/tstapler/stelekit/commit/1bd4d2ca672f35861103f8f62b1e42b9b5a69cd3))
* **test:** deflake disk-conflict rename tests ([5582771](https://github.com/tstapler/stelekit/commit/558277130aad25a262dd06bc11add401d4089ef3))
* **web:** never enqueue a host write under an unstripped absolute path ([#283](https://github.com/tstapler/stelekit/issues/283)) ([7becc23](https://github.com/tstapler/stelekit/commit/7becc238c89627625e2a389df9ace401980689d2))
* **web:** reorder HostReconnectBanner params to satisfy Detekt ComposableParamOrder ([5dbf015](https://github.com/tstapler/stelekit/commit/5dbf01500d77b01cbd5d698545ea668d52ebad76))
* **web:** surface SyncDegraded folder-sync failures in a top banner ([#282](https://github.com/tstapler/stelekit/issues/282)) ([1efdd77](https://github.com/tstapler/stelekit/commit/1efdd771171d5342b07c37279f5a3b85ff866021))

## [0.74.0](https://github.com/tstapler/stelekit/compare/v0.73.0...v0.74.0) (2026-08-23)


### Features

* fix paranoid-mode DB sync gap, add git commit to settings version ([b8dcae6](https://github.com/tstapler/stelekit/commit/b8dcae6069ff8377ef44c173e42f16dff061fc92))
* **sync:** shared event-driven rescan scheduler for Android and web ([8e8eff4](https://github.com/tstapler/stelekit/commit/8e8eff489070949393fa293cc0d6163d254fce11))


### Bug Fixes

* **android:** heal today-journal duplicate from warm-start Phase-1 race ([d38dd92](https://github.com/tstapler/stelekit/commit/d38dd92a68bd5e9ea8f59cd38dcf7db0e720f686))
* **db:** emit write-actor invalidation after op() completes, not before ([74afc62](https://github.com/tstapler/stelekit/commit/74afc62fd5e37357cfe73880fe1ac8b2c2ac2a0e))
* **parser:** sanitize restricted control chars instead of aborting page load ([#274](https://github.com/tstapler/stelekit/issues/274)) ([1528d06](https://github.com/tstapler/stelekit/commit/1528d06500fe52842787c367b2398000640f6fb2))
* **test:** make DiskConflictResolutionTest rename assertion deterministic ([#277](https://github.com/tstapler/stelekit/issues/277)) ([4be9651](https://github.com/tstapler/stelekit/commit/4be9651462bb38e778e509112712f7b3280dc64b))
* **test:** synchronize on coordinator events, not flow completion ([#276](https://github.com/tstapler/stelekit/issues/276)) ([c4bf074](https://github.com/tstapler/stelekit/commit/c4bf074d52b7242cf658386307a247ac54794981))

## [0.73.0](https://github.com/tstapler/stelekit/compare/v0.72.1...v0.73.0) (2026-08-18)


### Features

* **slo:** add platform-aware disk-IO thresholds and span instrumentation ([676211e](https://github.com/tstapler/stelekit/commit/676211e02d3ed41440557190b1b4f23267767669))


### Bug Fixes

* **bazel:** grant common_test_fixtures friend access to jvm_main_lib ([#272](https://github.com/tstapler/stelekit/issues/272)) ([671eccd](https://github.com/tstapler/stelekit/commit/671eccdd8117210a483d1417abb86f4305a358b3))
* **bazel:** use python3 instead of sed for unxcfg.h patch in MODULE.bazel ([936759b](https://github.com/tstapler/stelekit/commit/936759b68a7538856cfe1206900bfd57e4837316))
* **bazel:** vendor rules_android to remove CI network fetch flakiness ([0093858](https://github.com/tstapler/stelekit/commit/0093858263ef71cb5f3b26104cd2361e90665217))
* **git:** always encode GitRefUpdateRequest.force ([c41310f](https://github.com/tstapler/stelekit/commit/c41310f1613593abb3739442da340199181b85f9))
* **sync:** enforce graph-rooted paths in HostDirectorySync via GraphRootedPath ([2f19507](https://github.com/tstapler/stelekit/commit/2f195073210a509bc6557ad1ae5bd25acf5ad82f))
* **sync:** preserve existing updatedAt when file mtime is unresolved ([43912e3](https://github.com/tstapler/stelekit/commit/43912e315bac4f0bce5a84aecca3c2f73afe39f1))
* **sync:** re-poll host path after own-write suppression clears ([#271](https://github.com/tstapler/stelekit/issues/271)) ([79724e1](https://github.com/tstapler/stelekit/commit/79724e1f812ff651d3542eb1d3adb2421ed35896))
* **ui:** show full timestamp in All Pages modified/created columns ([f9e6acf](https://github.com/tstapler/stelekit/commit/f9e6acf2ad462aee06aed339d831b7c42c16859b))
* **web:** propagate FileSystemObserver errors instead of swallowing them ([c64a874](https://github.com/tstapler/stelekit/commit/c64a874ed13b17735965bfef7c20b37ddbb4da5e))
* **web:** show host-directory connection status in graph switcher ([6f86a1e](https://github.com/tstapler/stelekit/commit/6f86a1e5241a50801f0f1feff0762d7ffa90279a))
* **web:** skip dotfiles/dot-dirs during host-directory walks, notify DB on host-only-new files ([6cdf224](https://github.com/tstapler/stelekit/commit/6cdf224653f080c56c05a567c6c855c3d5f79d40))
* **web:** surface local-folder picker errors and cross-tab OPFS lock contention ([44f5134](https://github.com/tstapler/stelekit/commit/44f51343637c723e0a9ef757aa18e4e5c626b6da))

## [0.72.1](https://github.com/tstapler/stelekit/compare/v0.72.0...v0.72.1) (2026-08-11)


### Bug Fixes

* **android:** normalize whitespace artifacts in share-capture text ([#269](https://github.com/tstapler/stelekit/issues/269)) ([e9a82d9](https://github.com/tstapler/stelekit/commit/e9a82d9a5cfb48819aae33eb1e96f64ce58d3a71))
* **demo-graph:** wire effectiveFileSystem into all demo-graph consumers ([fb89b2b](https://github.com/tstapler/stelekit/commit/fb89b2ba873ec72867c4d29d3ce18e77b298190f))
* **sync:** persist off-page host-directory changes to DB immediately ([9824a1c](https://github.com/tstapler/stelekit/commit/9824a1cd7b1b75d155e62eff3191b961f81988e6))
* **types:** replace empty-string sentinels with nullable types for absence ([6cd7490](https://github.com/tstapler/stelekit/commit/6cd7490f0159728529c68585c6c8ae8f0c413ffc))
* **ui:** make DiskConflict.editingBlockUuid null instead of a "" sentinel ([e54ecc3](https://github.com/tstapler/stelekit/commit/e54ecc385233962574d333e9c43958c457036ed3))
* **web:** show real app version instead of hardcoded "dev" ([785f4c2](https://github.com/tstapler/stelekit/commit/785f4c26c12ce6e1b2ea8464ee54a219b1f31afa))

## [0.72.0](https://github.com/tstapler/stelekit/compare/v0.71.5...v0.72.0) (2026-08-10)


### Features

* **graphs:** support moving a graph's folder, fix host-reconnect + wasmjs CI ([#261](https://github.com/tstapler/stelekit/issues/261)) ([0fb66b1](https://github.com/tstapler/stelekit/commit/0fb66b1a74c85be56990d1c58080ddf3742c013b))
* **host-sync:** add prominent banner for silent folder permission loss ([d966138](https://github.com/tstapler/stelekit/commit/d96613861b2d873a036e0d33edf660594f36d9f4))


### Bug Fixes

* **host-sync:** auto-apply host file changes for pages not currently open ([6683ab5](https://github.com/tstapler/stelekit/commit/6683ab5f7059b563a6a46e23b515fd6cf7b57edd))
* **host-sync:** buffer host-conflict callbacks lost to startup race ([ea4deea](https://github.com/tstapler/stelekit/commit/ea4deeab45c21ea9e4de76f4b6ffe425d416087b))
* **parser:** detect bulleted headings and other block constructs correctly ([#260](https://github.com/tstapler/stelekit/issues/260)) ([b9376b2](https://github.com/tstapler/stelekit/commit/b9376b2b1986ec42b5fc02dcf39869c91c744f4d))
* **tags:** auto-resolve on-device LLM tag suggestions that freeze on Downloading... ([#262](https://github.com/tstapler/stelekit/issues/262)) ([1d0fdfa](https://github.com/tstapler/stelekit/commit/1d0fdfae6c43a900801fcc197e42fb2bc9219391))
* **tests:** move JVM-only transfer tests out of commonTest to unblock wasmJs compilation ([01d39d3](https://github.com/tstapler/stelekit/commit/01d39d345314f21337352eec1018667490a8664d))
* **ui,sync:** reconcile stale pendingConflicts entries and retry stuck host writes ([7abb2da](https://github.com/tstapler/stelekit/commit/7abb2daf5eae190fd45e84a5f7efca84f6177c2f))

## [0.71.5](https://github.com/tstapler/stelekit/compare/v0.71.4...v0.71.5) (2026-07-24)


### Bug Fixes

* **android:** harden camera capture hang fix (post-[#256](https://github.com/tstapler/stelekit/issues/256) review findings) ([#257](https://github.com/tstapler/stelekit/issues/257)) ([6369b87](https://github.com/tstapler/stelekit/commit/6369b87553355dcf7ae0d9199b4e91c7ff78a1ad))

## [0.71.4](https://github.com/tstapler/stelekit/compare/v0.71.3...v0.71.4) (2026-07-24)


### Bug Fixes

* **android:** prevent camera capture dialog from hanging forever ([#256](https://github.com/tstapler/stelekit/issues/256)) ([e5b8d12](https://github.com/tstapler/stelekit/commit/e5b8d127060e34f59f27de515e15e316723521f4))
* **db:** serialize wasm SQLite transactions to prevent nested-transaction crash ([eb27c6d](https://github.com/tstapler/stelekit/commit/eb27c6d5606311a64b7ef2a886bba949baecfabe))
* **journals:** live-reload today's page on disk change ([3e56056](https://github.com/tstapler/stelekit/commit/3e56056318623eb7e1e522205e946728f98a2988))
* **sync:** drain reconciliation-queued browser-only writes instead of leaving them stuck ([9f3f19a](https://github.com/tstapler/stelekit/commit/9f3f19a69cc4884e88cbbf8989bff22f6163955a))
* **ui:** fix All Pages staleness, add browser-only sync banner, web back button, and copy path ([8dc8104](https://github.com/tstapler/stelekit/commit/8dc8104550d79c40d4190a49cfc478eda8fbdbb1))
* **ui:** fix mobile modal sizing in settings and page-link search ([#255](https://github.com/tstapler/stelekit/issues/255)) ([24856e1](https://github.com/tstapler/stelekit/commit/24856e14d16896e956f488e63829a9c71d3dfc89))
* **ui:** resolve tap-vs-selection gesture race on block rows ([#253](https://github.com/tstapler/stelekit/issues/253)) ([2015b5e](https://github.com/tstapler/stelekit/commit/2015b5edb0fa4e5840fa8ca9e4c6322e94d8cd96))
* **ui:** suppress false-positive disk-conflict dialog when block content matches ([51aee91](https://github.com/tstapler/stelekit/commit/51aee91f4f1056bf5e0ad8b880ee2009b9d899ff))

## [0.71.3](https://github.com/tstapler/stelekit/compare/v0.71.2...v0.71.3) (2026-07-20)


### Bug Fixes

* **kmp:** resolve unmerged conflict markers committed to main in [#250](https://github.com/tstapler/stelekit/issues/250) ([693c5c4](https://github.com/tstapler/stelekit/commit/693c5c4e00ceb5bbb3589a25a6b5de00a1c22d45))
* **kmp:** serialize block splits against concurrent content mutations ([a6a651f](https://github.com/tstapler/stelekit/commit/a6a651ff23670bc91812606e111d6c8d9175ff36))
* **ui:** make unresolved-conflicts banner actually surface conflicted pages ([8b1a81f](https://github.com/tstapler/stelekit/commit/8b1a81f7e824f659e2d46b3fe6d90ea0fe153c8c))

## [0.71.2](https://github.com/tstapler/stelekit/compare/v0.71.1...v0.71.2) (2026-07-18)


### Bug Fixes

* **transfer:** assign collisionChannel before emitting CollisionDetected ([#248](https://github.com/tstapler/stelekit/issues/248)) ([1de0384](https://github.com/tstapler/stelekit/commit/1de03844a101373a98c905bdb17fd8869236d239))

## [0.71.1](https://github.com/tstapler/stelekit/compare/v0.71.0...v0.71.1) (2026-07-18)


### Bug Fixes

* **test:** close QrTransferCoordinatorTest's real event-capture race with CoroutineStart.UNDISPATCHED ([#246](https://github.com/tstapler/stelekit/issues/246)) ([56a3d3d](https://github.com/tstapler/stelekit/commit/56a3d3d588c7e21ae489497b9c6f9686600c52a7))

## [0.71.0](https://github.com/tstapler/stelekit/compare/v0.70.0...v0.71.0) (2026-07-18)


### Features

* **web:** local folder live sync (write-through, external-change detection, cross-tab locks) ([#245](https://github.com/tstapler/stelekit/issues/245)) ([da00bae](https://github.com/tstapler/stelekit/commit/da00bae141255e46044e5eedd4ac8756706e9516))


### Bug Fixes

* **ui:** resolve tap-vs-selection race by consolidating gesture recognizers per block row ([#240](https://github.com/tstapler/stelekit/issues/240)) ([dc94048](https://github.com/tstapler/stelekit/commit/dc94048f63ff051d5720d45855577df70144a8c3))

## [0.70.0](https://github.com/tstapler/stelekit/compare/v0.69.1...v0.70.0) (2026-07-16)


### Features

* **drag-reorder:** implement UX punch list for block reordering ([#237](https://github.com/tstapler/stelekit/issues/237)) ([2d624d4](https://github.com/tstapler/stelekit/commit/2d624d4a87fb149b046065af6234371cd076b332))
* **git:** implement WASM git write-back for web sync (closes BUG-005 Phase 2) ([#239](https://github.com/tstapler/stelekit/issues/239)) ([bb063ef](https://github.com/tstapler/stelekit/commit/bb063efedafc335a28b248597fe2943524132cc4))
* **links:** index parenthetical content as a page-name alias too ([c2658b2](https://github.com/tstapler/stelekit/commit/c2658b21bb646ca5c1a8ef6cb4ec4ff91994f46c))
* **web:** PWA install + offline durability for the browser app ([f8608b8](https://github.com/tstapler/stelekit/commit/f8608b82979c09578e13f37b17eb19711ad24de4))


### Bug Fixes

* **android:** drag-to-reorder blocks never actually moved (stelekit[#238](https://github.com/tstapler/stelekit/issues/238)) ([98b36a9](https://github.com/tstapler/stelekit/commit/98b36a9b8856cb52ec43d57e5ad35c9717d87452))
* **ci:** satisfy detekt ComplexCondition in PageNameIndex alias registration ([6426ecb](https://github.com/tstapler/stelekit/commit/6426ecb03cab55be57a19a5c610233e5bd533cad))
* **db:** remove O(pages×blocks) UPDATE from pages_backlink_count migration ([cdcff5e](https://github.com/tstapler/stelekit/commit/cdcff5ef02c2e52c757fc8d6e46b50686ec4405a))
* **migration:** handle concurrent switchGraph races on migration_changelog ([d63b882](https://github.com/tstapler/stelekit/commit/d63b88289a474bc5a04e8a3137b9eaa7ada328cf))
* **pages:** replace evictable cache fallback with artifact download for web demo ([7c704fc](https://github.com/tstapler/stelekit/commit/7c704fcddb32a29f9a89836dbee5c464790db8d4))
* **parser:** fix exponential blowup in InlineParser on unmatched brackets ([11b9e62](https://github.com/tstapler/stelekit/commit/11b9e6270442ccd4dffe2d3c718d69fc60c612f7))
* **test:** eliminate lost-event race in QrTransferCoordinatorTest ([eaaf0b3](https://github.com/tstapler/stelekit/commit/eaaf0b32be8e7171be6d5f127ee378d1d56cdef6))
* **web:** prevent the coming-soon regression from recurring, protect existing clients from bad deploys ([47b97c1](https://github.com/tstapler/stelekit/commit/47b97c11821f1aa39ce252acc6fc9338442ce809))
* wiki-link insertion ordering bugs ([#234](https://github.com/tstapler/stelekit/issues/234)) ([001942a](https://github.com/tstapler/stelekit/commit/001942a5222025c9e763bbcb3f68b371ef100479))


### Performance Improvements

* **ci:** enable persistent/multiplexed workers for Android dex/desugar ([9c24454](https://github.com/tstapler/stelekit/commit/9c244541ad74cb2549b3e8795eb2a0818e725502))


### Reverts

* **ci:** drop persistent_multiplex_android_tools, breaks Bazel Android build ([94f44db](https://github.com/tstapler/stelekit/commit/94f44db6ecaaf05842f39f669b24c34406b54f16))

## [0.69.1](https://github.com/tstapler/stelekit/compare/v0.69.0...v0.69.1) (2026-07-14)


### Bug Fixes

* **detekt:** remember(context) for PreviewView constructor arg ([331b3ca](https://github.com/tstapler/stelekit/commit/331b3cab04856d48ad85e64180ea7d4eda4e8031))

## [0.69.0](https://github.com/tstapler/stelekit/compare/v0.68.0...v0.69.0) (2026-07-13)


### Features

* **android:** AndroidCameraFrameSource via CameraX ImageAnalysis ([80a7c99](https://github.com/tstapler/stelekit/commit/80a7c996df750966625c3142d770b54911357e6f))
* **android:** replace headless capture with CameraX viewfinder dialog ([0daeeae](https://github.com/tstapler/stelekit/commit/0daeeae0e199a484b06a4d52ceffa02353d569db))
* **desktop:** wire Send via QR entry point + JVM round-trip coverage ([9b537e8](https://github.com/tstapler/stelekit/commit/9b537e8cdc244af1c33708917061ef98811afe48))
* **ios:** CoreImage QrCodec encode actual + send entry point wiring ([c87ad73](https://github.com/tstapler/stelekit/commit/c87ad73b91f263d8d41ac51c2fa240ac5a88f007))
* **qr-decode:** render a real CameraX preview behind the scan reticle ([375db50](https://github.com/tstapler/stelekit/commit/375db5011aa82dcf9f42f91577246837b96929a1))
* **sensor:** CameraFrameSource interface and no-op default ([8c73967](https://github.com/tstapler/stelekit/commit/8c7396777f49bf250da691e599b3af9c55e347ac))
* **transfer:** air-gapped QR page transfer between devices ([3899224](https://github.com/tstapler/stelekit/commit/389922467862b0e8008884a788e8a58d87cda263))
* **transfer:** carry real page name through the QR wire payload, closing the synthesized-placeholder-name gap ([5e5ca25](https://github.com/tstapler/stelekit/commit/5e5ca258d77b02444b50d45e55771798dc8269da))
* **transfer:** distinguish locked-on vs searching reticle state (validation.md criterion 14) ([130149c](https://github.com/tstapler/stelekit/commit/130149c19ac2d4b2c08654a0e1db75c088f76b06))
* **transfer:** fountain codec and chunk buffer with proof-gated reassembly ([a4f53dc](https://github.com/tstapler/stelekit/commit/a4f53dc86a658d918d8ac9eed9c67c4a797e6c2d))
* **transfer:** FrameTransport seam, QrCodec ZXing actuals, QrFrameTransport adapter ([498bf44](https://github.com/tstapler/stelekit/commit/498bf44613929abe810eb6fe05c8a8e805c566fb))
* **transfer:** protocol core foundation — serializer, error types, newtypes, air-gap guard ([b13f27b](https://github.com/tstapler/stelekit/commit/b13f27b7e8336492e5d838c4f9b94ba37167276f))
* **transfer:** QR decoder coordinator, ViewModel, screen, and import service ([4a01b82](https://github.com/tstapler/stelekit/commit/4a01b822884f0e7ed419d9b19fa1ed4a5d600580))
* **transfer:** QR encoder ViewModel, screen, and send entry point ([7ab5030](https://github.com/tstapler/stelekit/commit/7ab5030a39bfeb742ef99200c2dd6c2d4ed75959))
* **transfer:** round-trip fidelity gate, stall timer, structured logging, concurrent-sender handling ([464f748](https://github.com/tstapler/stelekit/commit/464f7485c345c547598d8643528f4b8d6c497262))


### Bug Fixes

* **build:** add kotlin-reflect to androidUnitTest dependencies ([e08475d](https://github.com/tstapler/stelekit/commit/e08475d48719d9272b372f32326cbc72df51e34d))
* **build:** wire camera-view Bazel dep, add missing wasmJs QrCodec actual ([680f468](https://github.com/tstapler/stelekit/commit/680f468cea66012323f21dfd35c7ace425c3c124))
* **qr-decode:** fix subscription race in shared camera-flow (CI flake root cause) ([3143f3e](https://github.com/tstapler/stelekit/commit/3143f3ea64e928f7546ea44e78d4fc514f853d2e))
* **qr-decode:** reach PermissionDenied preflight and show distinct copy per reason ([754831e](https://github.com/tstapler/stelekit/commit/754831e6ea3ac157ee1c9f83243d7d02f4dbc109))
* **qr-decode:** share one camera-flow subscription, bind additively, volatile coordinator fields ([e052539](https://github.com/tstapler/stelekit/commit/e0525391f6b9bbe22aca2aa1d3a0595a5db45284))
* **qr-decode:** unique per-import pagePath and non-destructive overwrite rollback ([aa4a0dd](https://github.com/tstapler/stelekit/commit/aa4a0dd1eba4271818c4340b1c637d2ab7e4a7d5))
* **qr-decode:** wire PayloadTooLarge decode-side, remove dead IncompleteTransfer/TransferCancelled ([92da8a4](https://github.com/tstapler/stelekit/commit/92da8a441940bc7919796ce439075d211671856d))
* **qr-transfer:** reject oversized payloads before ZXing render in QrCodec.jvm ([f8c812d](https://github.com/tstapler/stelekit/commit/f8c812d2d8fa110db44b9f22414f8d6d83ea51e6))
* **transfer:** address PR [#221](https://github.com/tstapler/stelekit/issues/221) Copilot review comments ([c8360e6](https://github.com/tstapler/stelekit/commit/c8360e62a68bcb84f9855fc57b1b4539ed40adbb))
* **transfer:** bound fountain decoder work/memory against adversarial chunk sizes ([5fc5172](https://github.com/tstapler/stelekit/commit/5fc517289db2a811d60858c3661274a5d0c8f20e))
* **transfer:** rate-limit reduce-motion tap-to-advance to WCAG 2.3.1 2fps ceiling ([c8f96ae](https://github.com/tstapler/stelekit/commit/c8f96ae474083c33fd8341213b74559bacb67507))
* **transfer:** resolve detekt Compose-rules findings blocking CI ([cd43348](https://github.com/tstapler/stelekit/commit/cd43348d3c6eb79fe1c1c512076ade199e09ea9e))
* **transfer:** volatile QrEncodeViewModel pacing state for cross-thread visibility ([c463261](https://github.com/tstapler/stelekit/commit/c46326117471f978e640e5b75599d6df09e2dc53))
* **transfer:** widen ZXing try/catch, volatile TransferSession fields ([46f5e52](https://github.com/tstapler/stelekit/commit/46f5e52503034517d10c36d0aaa970d06860613f))
* **transfer:** wire Import via camera entry point (decode-side equivalent of 9b537e8cdc) ([e90f253](https://github.com/tstapler/stelekit/commit/e90f253b4832f16164834ad72f3a99f61d771d12))

## [0.68.0](https://github.com/tstapler/stelekit/compare/v0.67.0...v0.68.0) (2026-07-11)


### Features

* **suggestions:** unified inbox for matcher and LLM suggestions on page scan ([61b894c](https://github.com/tstapler/stelekit/commit/61b894cffec8bdee684ebb7b7e46c32d6af6ddca))

## [0.67.0](https://github.com/tstapler/stelekit/compare/v0.66.0...v0.67.0) (2026-07-10)


### Features

* **assets:** pinch-zoom fixes, background swatches, and measurement annotate on image viewer ([ac1eef9](https://github.com/tstapler/stelekit/commit/ac1eef9289537c80dd526d45907fc3bd2cbb58bb))


### Bug Fixes

* **assets:** clip zoomed image to the viewer's bounds ([fd9dd23](https://github.com/tstapler/stelekit/commit/fd9dd231dfba506324b9f2f962dd9e0e47edcd97))
* **assets:** create matching Block for synthesized annotations, move switchGraph close off UI thread ([614da88](https://github.com/tstapler/stelekit/commit/614da885e2bf1d9554d50253ecc2edef2047a940))
* **db:** don't let a stale-factory close failure abort switchGraph ([f24fa1e](https://github.com/tstapler/stelekit/commit/f24fa1eb0849015ce52144c9ae80248574b3ecb3))
* **desktop:** isolate ./gradlew run from the real graph, checkpoint WAL on close ([d45acf8](https://github.com/tstapler/stelekit/commit/d45acf87d9198665a017f5151bb65d8c89a73e1a))

## [0.66.0](https://github.com/tstapler/stelekit/compare/v0.65.1...v0.66.0) (2026-07-10)


### Features

* **tags:** add explicit Scan button for bulk journal LLM tag suggestions ([2681e98](https://github.com/tstapler/stelekit/commit/2681e98bb274f9388a3887586e359af95d3b8413))
* **tags:** background LLM suggestions with app-startup preload and result cache ([b307c72](https://github.com/tstapler/stelekit/commit/b307c729db03f12941f3a73d2ed2c2e48d8ce331))


### Bug Fixes

* **lint:** resolve 3 Detekt violations from previous commits ([b234527](https://github.com/tstapler/stelekit/commit/b2345271b4c63f80fdc53d6700e7486e8e3b62d3))

## [0.65.1](https://github.com/tstapler/stelekit/compare/v0.65.0...v0.65.1) (2026-07-10)


### Bug Fixes

* **tags:** preload on-device model and increase suggestion timeout to 90s ([e080c8d](https://github.com/tstapler/stelekit/commit/e080c8d96c4ae8b3762bd1980c9876b5ef851ec7))

## [0.65.0](https://github.com/tstapler/stelekit/compare/v0.64.0...v0.65.0) (2026-07-09)


### Features

* **journals:** add per-entry overflow menu with export and suggest tags ([4daee78](https://github.com/tstapler/stelekit/commit/4daee78915aefe920608f1198df35d1bf647f73f))


### Bug Fixes

* **mobile:** fix block drag conflicting with selection mode, add Select All ([c96fdde](https://github.com/tstapler/stelekit/commit/c96fdded7bb9695f858ed6b09c3c6a5d44bafed9))
* **tags:** trigger ML Kit model download and include block content in prompt ([19efb39](https://github.com/tstapler/stelekit/commit/19efb39f3549301b36fa82d33eb1e39534cbd83e))

## [0.64.0](https://github.com/tstapler/stelekit/compare/v0.63.0...v0.64.0) (2026-07-07)


### Features

* **web:** demo graph as dedicated named graph in switcher ([27bef53](https://github.com/tstapler/stelekit/commit/27bef530e3959a3887e602abe5878e23668e4401))


### Bug Fixes

* **db:** make GraphManager registry updates atomic to fix flaky lifecycle tests ([81b6db3](https://github.com/tstapler/stelekit/commit/81b6db34b31147d33675ed52690a7524ba660b43))

## [0.63.0](https://github.com/tstapler/stelekit/compare/v0.62.0...v0.63.0) (2026-07-07)


### Features

* **editor:** rich editing experience overhaul ([#208](https://github.com/tstapler/stelekit/issues/208)) ([afc94fd](https://github.com/tstapler/stelekit/commit/afc94fd3276bef7a9f9e3cd8c683b3c06c9e5a91))


### Bug Fixes

* **build:** wire generateDemoFileSystem to the real Android compile tasks ([#211](https://github.com/tstapler/stelekit/issues/211)) ([08afa7f](https://github.com/tstapler/stelekit/commit/08afa7f4cd36ef27461602b07293fc617049ab66))

## [0.62.0](https://github.com/tstapler/stelekit/compare/v0.61.0...v0.62.0) (2026-07-07)


### Features

* **web:** wire app icon as browser favicon ([4a22a71](https://github.com/tstapler/stelekit/commit/4a22a71ed0e3dd99e033be37689a9f06745264e3))


### Bug Fixes

* **release:** collapse AppImage classpath to avoid launcher buffer overflow ([#206](https://github.com/tstapler/stelekit/issues/206)) ([91e087b](https://github.com/tstapler/stelekit/commit/91e087bd4628b1a328b3337ade56bb7d4872fd08))
* **ui:** resolve Detekt failures blocking main CI ([#209](https://github.com/tstapler/stelekit/issues/209)) ([1a0af50](https://github.com/tstapler/stelekit/commit/1a0af50766bf17552af3819b013c9949a31e8c72))

## [0.61.0](https://github.com/tstapler/stelekit/compare/v0.60.0...v0.61.0) (2026-07-05)


### Features

* **demo:** add demo graph isolation — in-memory sandbox with no disk writes ([b3c2fa1](https://github.com/tstapler/stelekit/commit/b3c2fa12c1af492fe63412645cbd613e027c61c0))


### Bug Fixes

* **ui:** resolve four UX bugs in DiskConflictDialog ([#203](https://github.com/tstapler/stelekit/issues/203)) ([7d72fd0](https://github.com/tstapler/stelekit/commit/7d72fd0282cd5d9ecf910843a1fa4b1be3c70cf7))

## [0.60.0](https://github.com/tstapler/stelekit/compare/v0.59.1...v0.60.0) (2026-07-05)


### Features

* **wasm:** seed demo content on first load; add directory import logging ([ee7947c](https://github.com/tstapler/stelekit/commit/ee7947c9711458ee00a6ea67c49802f0a2840495))


### Bug Fixes

* **db:** prevent JDBC pool deadlock in OperationLogger ([5c7b961](https://github.com/tstapler/stelekit/commit/5c7b96175b95522a13a9aebbc507f4c4f313a879))
* **observability:** remove SpanLogSink from LogManager on factory close ([3911134](https://github.com/tstapler/stelekit/commit/3911134d11550d8c1d05bd1cf463342fca2f07bf))
* **quality:** reflect-and-fix enforcement for this session's bugs ([84148bd](https://github.com/tstapler/stelekit/commit/84148bdd55ce6ab3d340d925685a250ed5072421))
* update tests and call sites for type-driven design refactors ([610de21](https://github.com/tstapler/stelekit/commit/610de216d4077b109e9512949277f73516edc115))
* **wasm:** fix graph switch stuck on Initializing overlay ([f87254c](https://github.com/tstapler/stelekit/commit/f87254cc84b7715612f3a06de264b5ff44ac4450))
* **wasm:** replace all sync executeAsList/executeAsOne/executeAsOneOrNull with async equivalents ([6f49ffa](https://github.com/tstapler/stelekit/commit/6f49ffa1d0cbc0a5b1c6d1d8f7d7dd6e7f363d4d))
* **wasm:** resolve await unresolved reference for showDirectoryPicker ([0c8b194](https://github.com/tstapler/stelekit/commit/0c8b19483d0bfee043fcbf8212c0ba7ec0833d17))
* **wasm:** use println instead of appLogger in onAddGraph lambda ([f5b237c](https://github.com/tstapler/stelekit/commit/f5b237ca1e0498214f524abc4b85090b29581654))
* **web:** restore OPFS persistence and wire up native directory picker ([f456513](https://github.com/tstapler/stelekit/commit/f4565134ad78070d995faf441da3e7877c535f1a))

## [0.59.1](https://github.com/tstapler/stelekit/compare/v0.59.0...v0.59.1) (2026-07-03)


### Bug Fixes

* **ci:** resolve CI failures, skip warm-start ANALYZE, add init timing logs ([#200](https://github.com/tstapler/stelekit/issues/200)) ([7f9ecbd](https://github.com/tstapler/stelekit/commit/7f9ecbdbcdd77b97acd085c9b657124f5e49ba30))
* **ui:** hide edit affordance for on-device provider rows ([b01ed75](https://github.com/tstapler/stelekit/commit/b01ed7574c223c9b30bc42b0c16a505e777dc01b))
* **ui:** show actual LLM error message; skip API key dialog for on-device providers ([bc0de57](https://github.com/tstapler/stelekit/commit/bc0de57fdc4c5051bb3e0b0952f2a90cc3488a63))
* **ui:** show actual LLM error; skip API key dialog for on-device providers ([49880fc](https://github.com/tstapler/stelekit/commit/49880fcc4180ac5ba64c041ffd7540dae16d5df5))
* **ui:** use allowlist (== REMOTE) not denylist (!= ON_DEVICE) in onEditProvider ([59c6e52](https://github.com/tstapler/stelekit/commit/59c6e5257cb9954aa3365a7a2ed39ff524164ad1))

## [0.59.0](https://github.com/tstapler/stelekit/compare/v0.58.1...v0.59.0) (2026-07-02)


### Features

* **llm:** unified multi-provider LLM abstraction, on-device parity, approval-gated edits ([3bd02fe](https://github.com/tstapler/stelekit/commit/3bd02fe926639ae4c9a154c52c8ba97ad13791a3))


### Bug Fixes

* **ci:** split Roborazzi screenshot tests out of Bazel's jvm_tests glob ([97bcda2](https://github.com/tstapler/stelekit/commit/97bcda2a8c6987a0621ac394a1a085d120a3267e))

## [0.58.1](https://github.com/tstapler/stelekit/compare/v0.58.0...v0.58.1) (2026-07-02)


### Bug Fixes

* **ci:** resolve pre-existing CI failures on main ([#198](https://github.com/tstapler/stelekit/issues/198)) ([9bd0280](https://github.com/tstapler/stelekit/commit/9bd028020c6c0bc567fddb3fb2e54b28d64de6d0))
* **db:** remove raw BEGIN/COMMIT from pages_section_id migration + pool hardening ([#195](https://github.com/tstapler/stelekit/issues/195)) ([24fcbc3](https://github.com/tstapler/stelekit/commit/24fcbc30b4f0acd102d03d23ccebfbcef9ea5221))

## [0.58.0](https://github.com/tstapler/stelekit/compare/v0.57.0...v0.58.0) (2026-07-01)


### Features

* **assets:** fully implement asset browser — thumbnails, detail, sort, pagination, tags, orphan, empty state + camera fix ([#188](https://github.com/tstapler/stelekit/issues/188)) ([02daad2](https://github.com/tstapler/stelekit/commit/02daad284c7d1074d4f219be72b534c6daa70a06))
* **wasm:** close browser platform gaps — image picker, share, file download, graph dialog ([#191](https://github.com/tstapler/stelekit/issues/191)) ([c10dd8c](https://github.com/tstapler/stelekit/commit/c10dd8cf9e14844a5021d59f21f6680363a69787))

## [0.57.0](https://github.com/tstapler/stelekit/compare/v0.56.0...v0.57.0) (2026-07-01)


### Features

* **clipboard:** block reorder persistence, copy-paste with CUT support, and algorithm extraction ([#192](https://github.com/tstapler/stelekit/issues/192)) ([5b7f639](https://github.com/tstapler/stelekit/commit/5b7f63979d3c0e8b739f7585c4c53ec0f7297511))

## [0.56.0](https://github.com/tstapler/stelekit/compare/v0.55.0...v0.56.0) (2026-06-24)


### Features

* **bazel:** migrate build system to Bazel with full CI ([#149](https://github.com/tstapler/stelekit/issues/149)) ([8b4cb25](https://github.com/tstapler/stelekit/commit/8b4cb25af002a4c2021c37fe0c6943dd67c686fc))
* **tags:** wire Suggest Tags button to MobileBlockToolbar ([#185](https://github.com/tstapler/stelekit/issues/185)) ([fb0ddc0](https://github.com/tstapler/stelekit/commit/fb0ddc053a90affd59a01fd45d02a6754902fe57))

## [0.55.0](https://github.com/tstapler/stelekit/compare/v0.54.0...v0.55.0) (2026-06-23)


### Features

* **imagemeter:** loupe magnifier, ripple, context hints, toolbar UX overhaul ([#183](https://github.com/tstapler/stelekit/issues/183)) ([1cc2b99](https://github.com/tstapler/stelekit/commit/1cc2b998cb765b9865edaa01defd34ecd03ef8f3))

## [0.54.0](https://github.com/tstapler/stelekit/compare/v0.53.1...v0.54.0) (2026-06-22)


### Features

* **sensor:** wire AndroidMotionSensorProvider and OnnxMonocularDepthEstimator at startup ([7883861](https://github.com/tstapler/stelekit/commit/78838612444110b9e0a347e45dcb9c7cb3ad1f53))


### Bug Fixes

* **calibration:** correct 1000× unit mismatch in ARCore and LiDAR depth providers ([1fcfbfe](https://github.com/tstapler/stelekit/commit/1fcfbfe2786f27844f358a1d297b1e261c207452))
* **capture:** show loading state while import runs, block premature dismiss ([54e9e55](https://github.com/tstapler/stelekit/commit/54e9e55fbdb6ce71a056ff9b9b03ef54a564db8e))
* **git-sync:** triad review fixes — schema, nav, UX, accessibility ([533fbba](https://github.com/tstapler/stelekit/commit/533fbbae030dd2e3f679fc376a900fb34b121b9a))
* **imagemeter:** repair three broken image behaviors on Android SAF graphs ([66ce7ca](https://github.com/tstapler/stelekit/commit/66ce7cab522b5c0469fb537076a6cae2f84c4e96))
* **journals:** provide LocalGraphRootPath inside JournalsView for image rendering ([d6dc254](https://github.com/tstapler/stelekit/commit/d6dc254cef8e227253d1061df94a0370d7de749e))
* **sensor:** enforce correctness structurally after reflect-and-fix ([db540fb](https://github.com/tstapler/stelekit/commit/db540fbb910c118bef73524c6741d7a0fb28d540))

## [0.53.1](https://github.com/tstapler/stelekit/compare/v0.53.0...v0.53.1) (2026-06-22)


### Bug Fixes

* **android:** fix SAF image display and gallery attachment ([#181](https://github.com/tstapler/stelekit/issues/181)) ([009857d](https://github.com/tstapler/stelekit/commit/009857d258a68b93ad9f845f52c7bb67e113d60f))
* **test:** time the hot-read path in GraphLoadTimingTest, not the cold write ([da309b0](https://github.com/tstapler/stelekit/commit/da309b01fbb0e15c6d7c293bcc24b8168d6d4519))

## [0.53.0](https://github.com/tstapler/stelekit/compare/v0.52.2...v0.53.0) (2026-06-21)


### Features

* **android:** switch to bundled SQLite with pluggable driver provider ([5a191f4](https://github.com/tstapler/stelekit/commit/5a191f48ad60a86120b22c81f2152e1852941ae0))


### Bug Fixes

* **android:** handle FTS5-unavailable devices on fresh install ([7b76394](https://github.com/tstapler/stelekit/commit/7b7639460db21adacf5eff23693f997366437a87))
* **ci:** remove backslash line continuations in android-benchmark script ([850a84a](https://github.com/tstapler/stelekit/commit/850a84a6502aafb7a002b57e7fa72b8a200c1329))
* **test:** include required created_at/updated_at in SqliteCapabilityTest INSERTs ([3299f8d](https://github.com/tstapler/stelekit/commit/3299f8d2b3884adbcd08845aa6cbb704df80d669))
* **test:** use spaced page name in FTS5 end-to-end test ([a87011d](https://github.com/tstapler/stelekit/commit/a87011d12c3ff27b09062a087d33ca956aad0ccd))

## [0.52.2](https://github.com/tstapler/stelekit/compare/v0.52.1...v0.52.2) (2026-06-21)


### Bug Fixes

* **db:** drop stale FTS5 triggers programmatically on FTS5-unavailable devices ([dcdffa5](https://github.com/tstapler/stelekit/commit/dcdffa5992d4894855de35e7ee5c537e166c423c))
* **db:** guard FTS5 triggers with WHEN clause to prevent crashes on devices lacking FTS5 ([7b08455](https://github.com/tstapler/stelekit/commit/7b084556ed654646c6677f1a82d9e1b15cb3f147))

## [0.52.1](https://github.com/tstapler/stelekit/compare/v0.52.0...v0.52.1) (2026-06-21)


### Bug Fixes

* **watcher:** remove racy mtime update from parseAndSavePage ([295fd1a](https://github.com/tstapler/stelekit/commit/295fd1afab820a8bf296eaa160c7f221ff048a4e))

## [0.52.0](https://github.com/tstapler/stelekit/compare/v0.51.0...v0.52.0) (2026-06-21)


### Features

* **db:** add libsql JNI driver with MVCC support for JVM and Android ([#171](https://github.com/tstapler/stelekit/issues/171)) ([18d8250](https://github.com/tstapler/stelekit/commit/18d8250cf3f6141fce243c4bca57ce7151797090))
* **db:** migrate wikilink_references to WITHOUT ROWID (Epic 5) ([3cdd025](https://github.com/tstapler/stelekit/commit/3cdd025078247c2dff219139e3315f05d5dcfbe3))
* **model:** BlockType sealed class with Unknown(raw) fallback (Epic 2) ([9393b9a](https://github.com/tstapler/stelekit/commit/9393b9aef0fce6f737004b1931429baf19defa47))


### Bug Fixes

* **android:** call enableWriteAheadLogging() to unlock SQLiteConnectionPool multi-reader ([6fb248c](https://github.com/tstapler/stelekit/commit/6fb248cfd3959e8c5311d2b4e1ae0c5b6ba55ac1))
* **android:** update CaptureViewModel to use fractional position; remove unused logger ([7f11b70](https://github.com/tstapler/stelekit/commit/7f11b705c6521b8e46e4d59950bf7b4630c14458))
* **bench:** pass benchConfig as Gradle project property not JVM system property ([db008d2](https://github.com/tstapler/stelekit/commit/db008d229dca7b2984331b6dae1393eac4b8b81a))
* post-merge compile errors — blockTypeFromString in splitBlock, CancellationException rethrow ([4e0521d](https://github.com/tstapler/stelekit/commit/4e0521d3ee0545e65defa43d0069ee03f6ad37e3))
* **test:** update PhotoInsertAndroidTest to compare BlockType sealed class not String ([fc8167e](https://github.com/tstapler/stelekit/commit/fc8167e15138542107866994854ebc72d8dfa74d))


### Performance Improvements

* **android:** eliminate SAF getLastModifiedTime from own-write path ([f6ba685](https://github.com/tstapler/stelekit/commit/f6ba6851685b63a2042822982ea1d6eef2ae5d6c))
* **android:** fire-and-forget SAF modtime update after parseAndSavePage ([5c599c6](https://github.com/tstapler/stelekit/commit/5c599c6fe9871242636f6f2efc621997137b9ec4))
* **android:** replace Requery with FrameworkSQLiteOpenHelperFactory (Epic 7) ([08bb18b](https://github.com/tstapler/stelekit/commit/08bb18b5f6e77c53735bf5c27bfd46dc926e5503))
* **android:** separate WAL read connection eliminates read/write lock contention ([a6eda9f](https://github.com/tstapler/stelekit/commit/a6eda9f0d0fabf6cf2b6ec917ed6cf154270e64e))
* **android:** yield DB connection between saveBlocks chunks to unblock reads ([6a93847](https://github.com/tstapler/stelekit/commit/6a9384711b75798f062ec44c6c0ca2bc295c8540))
* **db:** batch wikilink inserts — N individual INSERTs → 1 multi-row (Epic 4) ([a593c93](https://github.com/tstapler/stelekit/commit/a593c937715f549d9f2a046b602e5fa89f527451))
* **db:** eliminate O(n) sibling position shifts and N-call backlink recomputes ([83155e5](https://github.com/tstapler/stelekit/commit/83155e51769f34f23ae0c1c5ab86e86916e29a39))
* **db:** fix Android editor lag — separate wikilink index pass from block inserts ([a904b5d](https://github.com/tstapler/stelekit/commit/a904b5d03d1aca8d6e244ba2117e896794979dd8))
* **db:** fractional string positions for zero-shift block insertion (Epic 6) ([4d843be](https://github.com/tstapler/stelekit/commit/4d843be3f0ca347f2f205a19bd483f735c2b2aca))
* **db:** O(1) move/merge/delete-subtree — batch wikilink collection ([4c24d7a](https://github.com/tstapler/stelekit/commit/4c24d7a29a7fa84d47dbfa71b4d6ef2c9a5808cf))
* **db:** replace getBlockHierarchy BFS with WITH RECURSIVE CTE (Epic 3) ([80b4e33](https://github.com/tstapler/stelekit/commit/80b4e33e2dcfc2322e861046687f23ccea1bb21b))
* **editor:** zero DB reads for hot-path block writes (Phase 3 push events) ([4eeb68b](https://github.com/tstapler/stelekit/commit/4eeb68bcf9062f9f2dc07cd83202e230a22f8180))

## [0.51.0](https://github.com/tstapler/stelekit/compare/v0.50.0...v0.51.0) (2026-06-19)


### Features

* **docs:** enforce documentation coverage for all user-facing screens ([f2194b5](https://github.com/tstapler/stelekit/commit/f2194b568efafb93dbb36b460ca64eaf17316a34))


### Bug Fixes

* **android:** wire camera permission request and binary JPEG copy ([#175](https://github.com/tstapler/stelekit/issues/175)) ([173af54](https://github.com/tstapler/stelekit/commit/173af54028f664e3b8b78affcd48e065f04bea9a))
* **compose:** add missing remember keys for constructor-capturing lambdas ([47cc022](https://github.com/tstapler/stelekit/commit/47cc02296283dc5d72a455f2ab9f74d922f01e31))
* **demo:** suppress false git-detection banner; expand web and resource demo content ([c3015a7](https://github.com/tstapler/stelekit/commit/c3015a70be7c17a29315e4970e0851996017b9d6))
* **detekt:** repair broken PSI visitor recursion in 2 custom rules ([8da2b97](https://github.com/tstapler/stelekit/commit/8da2b972909aa0016de508bba2a3a3e62b195989))

## [0.50.0](https://github.com/tstapler/stelekit/compare/v0.49.2...v0.50.0) (2026-06-19)


### Features

* **db:** add BlockUpdateEvent sealed class and blockInvalidations SharedFlow ([1d998b2](https://github.com/tstapler/stelekit/commit/1d998b258e3c3e5a49cfc46b0a043685927167db))
* **release:** ad-hoc codesign macOS app bundle before DMG packaging ([844271c](https://github.com/tstapler/stelekit/commit/844271c167e18ef3a7c516e2e161bee6555be141))


### Bug Fixes

* **review:** address code review findings from /code:review ([00c9b5e](https://github.com/tstapler/stelekit/commit/00c9b5e675ceaf867204c1ef5ebeb87dd9766ccf))


### Performance Improvements

* **android:** reduce editing latency — debounce observer fanout, eliminate hot-path FTS merges, fix journal title nav ([05b5978](https://github.com/tstapler/stelekit/commit/05b597844ce62ee342f510fd7d6fb9ad66e77f01))
* **db:** add wikilink_references index for O(1) backlink counting ([386ffe9](https://github.com/tstapler/stelekit/commit/386ffe9a55ce889fbd0f3935cf3c1bec50673898))
* **db:** Phase 2 push payload — zero DB re-query for hot-path in-app block edits (ADR-012 Epic 3) ([667715a](https://github.com/tstapler/stelekit/commit/667715a4b90e01acf5a5f9755df08bcca9fc5e5d))
* **db:** replace reactive block subscriptions with page-scoped invalidation (ADR-012 Phase 1) ([fb16c1b](https://github.com/tstapler/stelekit/commit/fb16c1b4a80ee1bfafb5d0ae6952b5db1376edb4))

## [0.49.2](https://github.com/tstapler/stelekit/compare/v0.49.1...v0.49.2) (2026-06-18)


### Bug Fixes

* **db:** eliminate SQLITE_BUSY_SNAPSHOT by using BEGIN IMMEDIATE for all JVM transactions ([e341140](https://github.com/tstapler/stelekit/commit/e3411409d01149d69026db2d2ed13637a889fb13))


### Performance Improvements

* **db:** move FTS merge from per-save to post-bulk-index ([ea67faa](https://github.com/tstapler/stelekit/commit/ea67faac97c99d7cb708f5e8ae2b58084613d444))

## [0.49.1](https://github.com/tstapler/stelekit/compare/v0.49.0...v0.49.1) (2026-06-18)


### Bug Fixes

* **detekt:** suppress UnusedPrivateProperty on for-loop signal variable ([ed87003](https://github.com/tstapler/stelekit/commit/ed87003129acd2f4128e1ec31ba6e46c680f55c0))
* **wasm:** extract pragmaOptimizeAndClose expect/actual; debounce QueryStatsCollector ([77c7bbe](https://github.com/tstapler/stelekit/commit/77c7bbe723aa43dd5e73b2e583a99ad14e343596))


### Performance Improvements

* **telemetry:** batch telemetry writes — drain channel, coalesce histograms, single-transaction spans ([8f85ed7](https://github.com/tstapler/stelekit/commit/8f85ed74c78454fc0e4a1f4a41df187d00e3c83e))

## [0.49.0](https://github.com/tstapler/stelekit/compare/v0.48.3...v0.49.0) (2026-06-18)


### Features

* **db:** split telemetry tables into dedicated TelemetryDatabase ([91de722](https://github.com/tstapler/stelekit/commit/91de722edb9486405868dfcc2c406b5cd68f5a64))

## [0.48.3](https://github.com/tstapler/stelekit/compare/v0.48.2...v0.48.3) (2026-06-18)


### Bug Fixes

* **db:** correct PRAGMA optimize mask and call site per SQLite docs ([65ad04c](https://github.com/tstapler/stelekit/commit/65ad04cce8f57faada1e858e0ac62d2bffeb5d70))


### Performance Improvements

* **db:** fix write-actor priority flooding, span placement, and WAL autocheckpoint ([83cf1e8](https://github.com/tstapler/stelekit/commit/83cf1e8227149a297fe6637794b6b16652a11fb5))
* **db:** reduce busy_timeout and Android cache_size per pragma audit ([85e1f3f](https://github.com/tstapler/stelekit/commit/85e1f3f419cc7325e5c214fa3f1b7be37eab308e))

## [0.48.2](https://github.com/tstapler/stelekit/compare/v0.48.1...v0.48.2) (2026-06-18)


### Bug Fixes

* **git:** wire JvmGitRepository on desktop and keep OAuth code visible during polling ([#166](https://github.com/tstapler/stelekit/issues/166)) ([00df575](https://github.com/tstapler/stelekit/commit/00df5755bae06b88b7428fd3fc22740abbdb2f7d))
* **watcher:** journals page live refresh + Android detection reliability ([#165](https://github.com/tstapler/stelekit/issues/165)) ([27bf06d](https://github.com/tstapler/stelekit/commit/27bf06d3a37eea47d186272a560e707877628891))

## [0.48.1](https://github.com/tstapler/stelekit/compare/v0.48.0...v0.48.1) (2026-06-17)


### Performance Improvements

* **db:** batch actor writes, add telemetry spans, and enforce with lint ([637dd41](https://github.com/tstapler/stelekit/commit/637dd416a59061fcfc18dad064ba96d29065f2f3))

## [0.48.0](https://github.com/tstapler/stelekit/compare/v0.47.2...v0.48.0) (2026-06-17)


### Features

* **ci:** serve fdroid APKs via GitHub Releases redirect on Cloudflare Pages ([11da29b](https://github.com/tstapler/stelekit/commit/11da29b91b241ba7a25e0143c287d90029096b88))
* **perf:** show triggering SQL in Query Plans tab; persist samples across drain cycles ([82771b7](https://github.com/tstapler/stelekit/commit/82771b7e893f72fbf1c31bae0b235a6c6e6c5a78))


### Bug Fixes

* **ci:** fix release workflow — build demo on release, reduce APK set, drop deprecations ([2f7dfbb](https://github.com/tstapler/stelekit/commit/2f7dfbb6f95b5277c7d4f4e8067b3353239de079))
* **db:** add SchemaRunner start/complete log lines to db.MigrationRunner ([5918da3](https://github.com/tstapler/stelekit/commit/5918da31d29752b8b8d11d25213249d7ed74bfbb))


### Performance Improvements

* **db:** run ANALYZE blocks/pages unconditionally on every startup ([a81c0c1](https://github.com/tstapler/stelekit/commit/a81c0c1ac1ad48ee84d92addd9fe399941248c71))

## [0.47.2](https://github.com/tstapler/stelekit/compare/v0.47.1...v0.47.2) (2026-06-16)


### Bug Fixes

* **formula:** remove openjdk JVM swap on macOS to fix Empty installation error ([ed5398b](https://github.com/tstapler/stelekit/commit/ed5398bdac07069712ef20eef0c110fe446454c4))
* **ui:** enforce non-null BlockUuid for onAttachImage callback ([1a5b853](https://github.com/tstapler/stelekit/commit/1a5b85370348653f317ddba09b934baf72db5e25))


### Performance Improvements

* **db:** fix SCAN blocks regression, 0-byte export, and reduce write overhead ([e52607f](https://github.com/tstapler/stelekit/commit/e52607f60a0f3bb40088540374040b3f2302451a))

## [0.47.1](https://github.com/tstapler/stelekit/compare/v0.47.0...v0.47.1) (2026-06-16)


### Performance Improvements

* **db:** eliminate O(N²) backlink recompute, add indexes, enforce query plan coverage ([81c0ef7](https://github.com/tstapler/stelekit/commit/81c0ef7d6dde6379296f5ca34b288b9ab06d20be))

## [0.47.0](https://github.com/tstapler/stelekit/compare/v0.46.0...v0.47.0) (2026-06-16)


### Features

* **all-pages:** amber warning icon on conflicted pages in AllPages screen ([921611c](https://github.com/tstapler/stelekit/commit/921611c3b995ee8bc2602f44c88fd4aaadf24252))
* **perf:** export available on all tabs, logs export, fix picker latency, rename Traces→Events tab ([4f9b2c9](https://github.com/tstapler/stelekit/commit/4f9b2c90ba30acd62c837277b5a0ba7b9f763ab8))

## [0.46.0](https://github.com/tstapler/stelekit/compare/v0.45.0...v0.46.0) (2026-06-16)


### Features

* **journals:** amber warning icon on journal entries with pending disk conflicts ([930143e](https://github.com/tstapler/stelekit/commit/930143e21afcc20eaac4effeb26e007543c1c7de))


### Bug Fixes

* background disk conflicts, FTS merge perf, trace export on Android ([a17122b](https://github.com/tstapler/stelekit/commit/a17122b650e0314a9c9dda468d1a3f41983661f9))

## [0.45.0](https://github.com/tstapler/stelekit/compare/v0.44.0...v0.45.0) (2026-06-15)


### Features

* **perf:** gzip export, queryStats/queryPlan in report, perf indexes ([1812d96](https://github.com/tstapler/stelekit/commit/1812d96c5a0c552d58fc22a934b5b15040499e82))
* **perf:** track DB read queue wait and queue depth ([19493e9](https://github.com/tstapler/stelekit/commit/19493e93f3f2fbcf9d5208ed8a03e64b58eb38df))

## [0.44.0](https://github.com/tstapler/stelekit/compare/v0.43.0...v0.44.0) (2026-06-14)


### Features

* **perf:** FTS5 automerge control, diff-aware saves, batch N+1 fix, WAL checkpoint ([#156](https://github.com/tstapler/stelekit/issues/156)) ([7bd8ebe](https://github.com/tstapler/stelekit/commit/7bd8ebe57872895b69a7e9da8c836fc79aa02c47))

## [0.43.0](https://github.com/tstapler/stelekit/compare/v0.42.0...v0.43.0) (2026-06-14)


### Features

* **assets:** asset browser, typed subfolder routing, and ML pipeline ([#153](https://github.com/tstapler/stelekit/issues/153)) ([206fce7](https://github.com/tstapler/stelekit/commit/206fce763bd4836eee731539171d9010361922b5))
* **tags:** two-tier auto-tag suggestion engine for blocks ([#154](https://github.com/tstapler/stelekit/issues/154)) ([94c7af1](https://github.com/tstapler/stelekit/commit/94c7af123734db2ee6beb3fe47291e07055a19d2))


### Bug Fixes

* **android:** detect external file changes when sync tool preserves older timestamps ([65a3a14](https://github.com/tstapler/stelekit/commit/65a3a1471feff45e784b3cdfc1bd6e74f82e88bf))

## [0.42.0](https://github.com/tstapler/stelekit/compare/v0.41.3...v0.42.0) (2026-06-14)


### Features

* **perf:** embed git commit hash in performance exports ([ca301a1](https://github.com/tstapler/stelekit/commit/ca301a1e4bec10b4af3ee5e52fe731697c2a6236))


### Performance Improvements

* auto-discover histogram operations from ring buffer; add slow-case span attributes ([f889392](https://github.com/tstapler/stelekit/commit/f8893920642597c034c891e3b07a59bb9bb17312))
* fix Span.finish() inflating parent durations; add analyze-perf CLI ([626a617](https://github.com/tstapler/stelekit/commit/626a617ac4e6ebba7ce27ae83093d8b8d94875a0))
* instrument file reads and SaveBlocks queue wait for bottleneck diagnosis ([7a5b842](https://github.com/tstapler/stelekit/commit/7a5b8420a4c20dd920b279e8213429d416336cf7))
* tag every span with app.version + app.commit for regression tracking ([84426e3](https://github.com/tstapler/stelekit/commit/84426e3cb31dece23bf1d065e9b565248e2ba555))

## [0.41.3](https://github.com/tstapler/stelekit/compare/v0.41.2...v0.41.3) (2026-06-13)


### Bug Fixes

* **android:** request camera permission at capture time and enable GitHub OAuth device flow ([adb6238](https://github.com/tstapler/stelekit/commit/adb6238652a56f5495a86bfcfa3cd373006651ce))

## [0.41.2](https://github.com/tstapler/stelekit/compare/v0.41.1...v0.41.2) (2026-06-13)


### Bug Fixes

* **ci:** add xvfb-run to release safety gate jvmTest ([69d456e](https://github.com/tstapler/stelekit/commit/69d456e03cd8748752bf7312757816d33a07bb49))
* **git:** use kotlin.concurrent.Volatile in commonMain ([8add86e](https://github.com/tstapler/stelekit/commit/8add86e0f6b2add0e69ecf87f2a0130d2fcab33b))

## [0.41.1](https://github.com/tstapler/stelekit/compare/v0.41.0...v0.41.1) (2026-06-13)


### Bug Fixes

* **git-smart-sync:** address code review findings — safety, correctness, and test coverage ([5086e0f](https://github.com/tstapler/stelekit/commit/5086e0fda0bd5d8e654ef4a908620d0410550e96))

## [0.41.0](https://github.com/tstapler/stelekit/compare/v0.40.4...v0.41.0) (2026-06-12)


### Features

* **editor:** add camera capture button to editor toolbar ([#147](https://github.com/tstapler/stelekit/issues/147)) ([a555aaa](https://github.com/tstapler/stelekit/commit/a555aaa26fd6e7eac082bf7a13496a626f86df03))
* **git-smart-sync:** repo auto-detection, algorithmic journal merge, CLI sync ([6aef1db](https://github.com/tstapler/stelekit/commit/6aef1db5f719674647d3fe12c8483f68b54c888f))
* **git:** native file pickers and GitHub OAuth device flow in git setup ([2b188f2](https://github.com/tstapler/stelekit/commit/2b188f25936028b0bceae682872df378eebc49b7))


### Bug Fixes

* **android-auto:** add service label and sideload discovery guidance ([#146](https://github.com/tstapler/stelekit/issues/146)) ([70d7ad8](https://github.com/tstapler/stelekit/commit/70d7ad80284827b9584576e92b07c259eb1aa68e))
* **cask:** use non-deprecated macos depends_on syntax ([cb3ea88](https://github.com/tstapler/stelekit/commit/cb3ea882e794dad3e57311d26b2173e6f13417fc))
* **git-setup:** triad review fixes — accessibility, tests, Android SSH key wiring ([6c37055](https://github.com/tstapler/stelekit/commit/6c37055752960ae557a61354a6cc49def607fa67))
* **linux:** use wrapper script to run AppImage without FUSE ([3179edb](https://github.com/tstapler/stelekit/commit/3179edb2a8b894046e31c5dfbb317b003116b01c))

## [0.40.4](https://github.com/tstapler/stelekit/compare/v0.40.3...v0.40.4) (2026-06-11)


### Bug Fixes

* **android:** prevent crash when value class used as LazyColumn item key ([#143](https://github.com/tstapler/stelekit/issues/143)) ([3b0caa6](https://github.com/tstapler/stelekit/commit/3b0caa62e64e74d9a3d31eb2827bc0b088f8e0c2))

## [0.40.3](https://github.com/tstapler/stelekit/compare/v0.40.2...v0.40.3) (2026-06-11)


### Bug Fixes

* **android:** stop large-graph startup crash from uncaught Throwables on the ViewModel scope ([#141](https://github.com/tstapler/stelekit/issues/141)) ([dd96cd1](https://github.com/tstapler/stelekit/commit/dd96cd17c92322ce00f28a3752f9737f918afa12))

## [0.40.2](https://github.com/tstapler/stelekit/compare/v0.40.1...v0.40.2) (2026-06-09)


### Bug Fixes

* **android:** prevent OOM crash during large-graph warm reconciliation ([3d674c6](https://github.com/tstapler/stelekit/commit/3d674c6963dda80800499d20a1361ade6af6e853))

## [0.40.1](https://github.com/tstapler/stelekit/compare/v0.40.0...v0.40.1) (2026-06-09)


### Bug Fixes

* **stability:** crash-prevention refactors + fatalError recovery screen ([#138](https://github.com/tstapler/stelekit/issues/138)) ([3c0efac](https://github.com/tstapler/stelekit/commit/3c0efacdd2820664ff1fc6856ef3b1083a0109ad))

## [0.40.0](https://github.com/tstapler/stelekit/compare/v0.39.0...v0.40.0) (2026-06-09)


### Features

* **export:** unified Share/Export dialog with native share sheet and Google Docs ([#133](https://github.com/tstapler/stelekit/issues/133)) ([b5a755a](https://github.com/tstapler/stelekit/commit/b5a755ab9c4e9d9a307ad3cf2ae3fbe11fd558e8))


### Bug Fixes

* **android:** guard switchGraph against cancelling an in-progress init ([275291b](https://github.com/tstapler/stelekit/commit/275291b3047443384b831c70fc8f7d0cc465ba25))

## [0.39.0](https://github.com/tstapler/stelekit/compare/v0.38.4...v0.39.0) (2026-06-09)


### Features

* **android:** add Android Auto audiobook notes screen ([#134](https://github.com/tstapler/stelekit/issues/134)) ([fd08824](https://github.com/tstapler/stelekit/commit/fd088247e2e5770fd12ffa11415a4dcae7225076))


### Bug Fixes

* **android:** stop double-switchGraph race that crashes v0.38.4 on startup ([fd9e073](https://github.com/tstapler/stelekit/commit/fd9e07324e0bc1cd7fc7bff0a599495a8528bab2))
* **ci:** fix fdroid artifact structure and restore F-Droid Pages content ([4a1f1de](https://github.com/tstapler/stelekit/commit/4a1f1ded7063afdd35d00ce79912681f64386c92))
* **ci:** queue pages.yml runs instead of cancelling to protect build-demo ([554e22b](https://github.com/tstapler/stelekit/commit/554e22b8c2c6bd46874ed71093b126de97b66744))
* **ci:** raise build-demo timeout to 60 min and cache Kotlin/Native compiler ([84916cf](https://github.com/tstapler/stelekit/commit/84916cf0e92dc0183f6b2f4fb6e4cae0c986b037))
* **ci:** remove Playwright from build-demo — E2E tests already run in ci.yml ([82d8ffc](https://github.com/tstapler/stelekit/commit/82d8ffc533b9741e205ab9c1a29bc172741fc74a))
* **fdroid:** include APKs in Pages deployment so F-Droid downloads work ([9786555](https://github.com/tstapler/stelekit/commit/9786555ee08e25b8904198623ddcaa8fab38ba83))

## [0.38.4](https://github.com/tstapler/stelekit/compare/v0.38.3...v0.38.4) (2026-06-07)


### Bug Fixes

* **ci:** prevent Pages deploy failures from artifact size and deployment conflicts ([3c23053](https://github.com/tstapler/stelekit/commit/3c23053cd620a12c9e02b43bd172755cc214a8c1))

## [0.38.3](https://github.com/tstapler/stelekit/compare/v0.38.2...v0.38.3) (2026-06-07)


### Bug Fixes

* **android:** complete catchDbError coverage across all repository flows + add regression test ([9e09932](https://github.com/tstapler/stelekit/commit/9e09932b8c191cdb5f7dc05c3c4a14314968cafc))

## [0.38.2](https://github.com/tstapler/stelekit/compare/v0.38.1...v0.38.2) (2026-06-07)


### Bug Fixes

* **android:** add catchDbError to annotation and span repository flows ([e709864](https://github.com/tstapler/stelekit/commit/e709864108705a186c20f1f748f56ac56d1f1eb8))
* **ci:** bump release concurrency group to unblock queued runs ([4d0c112](https://github.com/tstapler/stelekit/commit/4d0c1121b18c9153ce66a485b19e251332f4a359))
* **ci:** cache Playwright browsers to prevent download hang in build-demo ([dc53ee2](https://github.com/tstapler/stelekit/commit/dc53ee2a00d7d56e0b3ee68f201b787a5280d57e))
* **ci:** prevent Playwright install from hanging indefinitely ([01e420b](https://github.com/tstapler/stelekit/commit/01e420ba74503a39948dee1fbc48e8e106cf0a46))
* **ci:** remove release workflow concurrency gate ([dfc0350](https://github.com/tstapler/stelekit/commit/dfc03504b0d87216452ccaf65f0872b94bd61082))
* **ci:** retry Homebrew formula push to handle concurrent release builds ([9cf9692](https://github.com/tstapler/stelekit/commit/9cf96928dba83539a20998d0d4b4b81e2d933809))
* **db:** replace pool.take() with polling loop to fix 58-min test hang ([fac90b2](https://github.com/tstapler/stelekit/commit/fac90b2636c9634ff8927ecf728437ed3f978c9a))
* **test:** resolve detekt violation and flaky GalleryViewModelTest ([78a6174](https://github.com/tstapler/stelekit/commit/78a61745e76f1153ba63c5411930b768743131f5))

## [0.38.1](https://github.com/tstapler/stelekit/compare/v0.38.0...v0.38.1) (2026-06-06)


### Bug Fixes

* **ci:** stop cancel-in-progress from tearing benchmark runs, fix 33-min test hang ([e12c9cb](https://github.com/tstapler/stelekit/commit/e12c9cb8e198596f519661c91a5d3f9ef12015c0))

## [0.38.0](https://github.com/tstapler/stelekit/compare/v0.37.0...v0.38.0) (2026-06-05)


### Features

* **google:** add isAuthenticated/getConnectedEmail/saveEmail/getEmail to auth interfaces ([9629373](https://github.com/tstapler/stelekit/commit/9629373002d90ff0a172ddba9e4486c2f6f2bb55))


### Bug Fixes

* **android:** catch Throwable in Application.onCreate to prevent Error crashes ([d943a77](https://github.com/tstapler/stelekit/commit/d943a7706a90811dca49b0a7b8ce96b19bd9fce2))
* **android:** fix startup crash — closed DB race in graph lifecycle ([1e8f66f](https://github.com/tstapler/stelekit/commit/1e8f66fba9b01a4d45a607e28c9a28393b7afad2))
* **ci:** remove pages concurrency group to prevent deploy cancellations ([ec25fd1](https://github.com/tstapler/stelekit/commit/ec25fd130505618a381e9e080b1ba95df7431e14))
* **fdroid:** always run update-fdroid job when workflow is triggered ([6dc1439](https://github.com/tstapler/stelekit/commit/6dc14392cac7e998fbf67472ffeca62bad5d26bd))

## [0.37.0](https://github.com/tstapler/stelekit/compare/v0.36.1...v0.37.0) (2026-06-04)


### Features

* **image-meter:** activate image meter — BLE panel, calibration UX, imperial units, full accessibility ([#126](https://github.com/tstapler/stelekit/issues/126)) ([8c9b314](https://github.com/tstapler/stelekit/commit/8c9b314fe7cadbfcfec3bdf310902e6edc6feb3a))


### Bug Fixes

* **android:** restore graph on process wake after hibernation ([#127](https://github.com/tstapler/stelekit/issues/127)) ([7d5cbdf](https://github.com/tstapler/stelekit/commit/7d5cbdfb583f3d0c5c906740b5cc10063be3ae1b))

## [0.36.1](https://github.com/tstapler/stelekit/compare/v0.36.0...v0.36.1) (2026-06-03)


### Bug Fixes

* **ci:** correct fdroid artifact path — upload-artifact strips common prefix ([2f46110](https://github.com/tstapler/stelekit/commit/2f461105079499018b0730e9b8496d0e479c44b4))
* **ci:** correct scan_apks.py path — uv --directory changes cwd ([3ffc909](https://github.com/tstapler/stelekit/commit/3ffc9099bed81d1695ea3debff2a62b9a18f945a))
* **ci:** ensure uv is available before syncing fdroid project ([50a84d5](https://github.com/tstapler/stelekit/commit/50a84d503b125dd801015fbbfc900ce434923755))
* **ci:** exclude v0.1.0 APK from fdroid repo — androguard can't parse it ([7df3c91](https://github.com/tstapler/stelekit/commit/7df3c9131ec6df90b96cee1f4c29d9babc8f6ea3))
* **ci:** make zizmor non-blocking until unpinned actions are SHA-pinned ([67fdaed](https://github.com/tstapler/stelekit/commit/67fdaed4bfa9f068ff9dad7504970ffbf8338c9e))
* **ci:** pin androguard==3.3.5 to fix APK v3 signature parsing crash ([a7a17b5](https://github.com/tstapler/stelekit/commit/a7a17b58f58acc869a3063d56a7e7f94e1370c88))
* **ci:** pre-scan APKs with androguard before fdroid update ([c5ccab1](https://github.com/tstapler/stelekit/commit/c5ccab112f2b661b6fb444c704935a95130b9121))
* **ci:** resolve shellcheck SC2015 in fdroid.yml and pages.yml ([094cf0b](https://github.com/tstapler/stelekit/commit/094cf0b7388d284e369c6da276e2de279b9f141b))
* **ci:** unblock jvmTestFast and Android benchmark compile errors ([cdc6165](https://github.com/tstapler/stelekit/commit/cdc616513c6c76366b893b58560a51a8a7137871))
* **ci:** uv project for fdroid — reproducible deps + own concurrency group ([c2d6c2b](https://github.com/tstapler/stelekit/commit/c2d6c2b4c4855f9974464ebbc0a4e69ca12412e1))
* **fdroid:** also test v3 signature parsing in pre-scan ([96690ee](https://github.com/tstapler/stelekit/commit/96690ee7e7d3b5c4ce05de6d8f0a6c114eb098bb))
* **fdroid:** patch NoOverwriteDict to support append+__iter__ for androguard 4.x ([913128f](https://github.com/tstapler/stelekit/commit/913128fed06f88d395567636347106015656cd77))
* **fdroid:** scan deeper — test get_android_resources not just APK init ([7bd47d2](https://github.com/tstapler/stelekit/commit/7bd47d2db7ad93009defcde649e5e718e9f046b4))
* **fdroid:** switch to androguard 4.x — 3.3.5 fails on all modern APK resource tables ([ed431ee](https://github.com/tstapler/stelekit/commit/ed431ee3ef5bec7ff48e41462f5ec7ae5f106e83))
* **model:** use expect/actual for value classes to fix JVM + Wasm compilation ([c61b64c](https://github.com/tstapler/stelekit/commit/c61b64cb8ebae499fd6a6dbd745a4040b4c20dd2))
* **wasm:** remove @JvmInline from commonMain value classes ([4bafe78](https://github.com/tstapler/stelekit/commit/4bafe781518f23cd3133993631b18cec366e0875))
* **web:** fix SQLite WASM bind bug + wire demo graph fallback ([#125](https://github.com/tstapler/stelekit/issues/125)) ([6cefca5](https://github.com/tstapler/stelekit/commit/6cefca52a54220e3cc92d4f08c2f6ee40c604a78))


### Performance Improvements

* **db:** eliminate FTS5 trigger storm on warm-path block saves ([3965f94](https://github.com/tstapler/stelekit/commit/3965f946f7c5c7b2d19e08166968c88bb7b11cba))

## [0.36.0](https://github.com/tstapler/stelekit/compare/v0.35.1...v0.36.0) (2026-06-02)


### Features

* **ui:** add reload-from-disk button + fix stale page reads + fix fdroid 404 ([c05854b](https://github.com/tstapler/stelekit/commit/c05854b23dd18483400c87dbabcf9ba9b5d63a5a))


### Bug Fixes

* **db:** replace mtime guard with watcher-driven dirty set for cache invalidation ([443c4e1](https://github.com/tstapler/stelekit/commit/443c4e1d4971b86939fec829f77f8ec0f799e5ec))

## [0.35.1](https://github.com/tstapler/stelekit/compare/v0.35.0...v0.35.1) (2026-06-01)


### Bug Fixes

* **ci:** call fdroid workflow directly from release.yml ([ed631b9](https://github.com/tstapler/stelekit/commit/ed631b9610310c550bb70be2fba808aa3c1ddaa2))


### Performance Improvements

* **db:** fix blocks full-table-scan, batch loadExistingBlocks, eager perf UI ([#121](https://github.com/tstapler/stelekit/issues/121)) ([c4f33a8](https://github.com/tstapler/stelekit/commit/c4f33a88b4caf5e84ab37e74295f07d8815c2c81))

## [0.35.0](https://github.com/tstapler/stelekit/compare/v0.34.0...v0.35.0) (2026-05-31)


### Features

* **export:** page export — 4 formats, clipboard, loading state, 108 tests ([#119](https://github.com/tstapler/stelekit/issues/119)) ([d840725](https://github.com/tstapler/stelekit/commit/d8407250d66ddf392e3c1d613a1e1aac73083628))

## [0.34.0](https://github.com/tstapler/stelekit/compare/v0.33.0...v0.34.0) (2026-05-31)


### Features

* **image-meter:** activate image meter — wiring, full UX spec, accessibility, imperial units ([#113](https://github.com/tstapler/stelekit/issues/113)) ([69f95b1](https://github.com/tstapler/stelekit/commit/69f95b1874042afd85ec47c919a128796753317c))


### Bug Fixes

* **android:** make shadow cache reliably pick up external file changes ([3982384](https://github.com/tstapler/stelekit/commit/3982384966c57f16944d583bec93a20ae9557c20))
* **ci:** trigger F-Droid update on release publish, not every push ([7c3e2dd](https://github.com/tstapler/stelekit/commit/7c3e2ddf031c38e01fa579ca81c93d33ec3f1093))

## [0.33.0](https://github.com/tstapler/stelekit/compare/v0.32.0...v0.33.0) (2026-05-31)


### Features

* **git:** vault-integrated credentials, conflict resolution, git sync UX ([#116](https://github.com/tstapler/stelekit/issues/116)) ([5b4fc9d](https://github.com/tstapler/stelekit/commit/5b4fc9d4e432a81191ba651bd7a41e9832ca637a))

## [0.32.0](https://github.com/tstapler/stelekit/compare/v0.31.1...v0.32.0) (2026-05-31)


### Features

* **android:** add voice-capture home screen widget ([8953afc](https://github.com/tstapler/stelekit/commit/8953afcc44751003dfba9d7b19599fb6b971ae2f))


### Bug Fixes

* **android:** fix share target not capturing URL or page title ([a630631](https://github.com/tstapler/stelekit/commit/a630631f23550ea0f6d5fab237cec70ef6373107))
* **search:** treat hyphens as token boundaries in FtsQueryBuilder ([#114](https://github.com/tstapler/stelekit/issues/114)) ([1b4f0ae](https://github.com/tstapler/stelekit/commit/1b4f0ae9ce784b1cbd5e1eb167d4ca200c198928))
* **voice:** address all code review findings in voice pipeline ([cb32495](https://github.com/tstapler/stelekit/commit/cb324953df290f0109200d6ceb24ca0ce0e0250d))
* **voice:** address UX review findings and code quality issues ([a25cb9e](https://github.com/tstapler/stelekit/commit/a25cb9e1b9e1ba60aef0345aacf40ecf351cc660))


### Performance Improvements

* **rename:** 97% latency reduction + pagination fixes + editor improvements ([#115](https://github.com/tstapler/stelekit/issues/115)) ([82186f9](https://github.com/tstapler/stelekit/commit/82186f9ffc9b9b58a7a0b2d873f5501f43856103))

## [0.31.1](https://github.com/tstapler/stelekit/compare/v0.31.0...v0.31.1) (2026-05-30)


### Bug Fixes

* **db:** add migration 5 to create query_stats for existing databases ([f35bf24](https://github.com/tstapler/stelekit/commit/f35bf2457940beb3179e4b9d31c81c3dd75f76b9))
* **db:** register query_stats migration in MigrationRunner for JVM ([dda495c](https://github.com/tstapler/stelekit/commit/dda495c5f3fadaf6a1a4f434a725a1805972eab8))
* **desktop:** pass app.version to packaged distribution via jvmArgs ([a9d462e](https://github.com/tstapler/stelekit/commit/a9d462e0a42c5d7cb1e8bfb273a0c331091ce8c8))

## [0.31.0](https://github.com/tstapler/stelekit/compare/v0.30.2...v0.31.0) (2026-05-30)


### Features

* **ui:** render markdown bold/italic in page title, search results, and snippets ([#108](https://github.com/tstapler/stelekit/issues/108)) ([aa7e5a5](https://github.com/tstapler/stelekit/commit/aa7e5a525cffaf6f73e86a99a78c838baeb76a5d))


### Bug Fixes

* **watch:** shadow stale-read drops external sync changes; no new-day journal ([#107](https://github.com/tstapler/stelekit/issues/107)) ([4fade3d](https://github.com/tstapler/stelekit/commit/4fade3d620390961402af6772931ca7287b3d3eb))

## [0.30.2](https://github.com/tstapler/stelekit/compare/v0.30.1...v0.30.2) (2026-05-29)


### Bug Fixes

* **android:** sync shadow cache before file reads to fix stale-content bug ([#105](https://github.com/tstapler/stelekit/issues/105)) ([b479bca](https://github.com/tstapler/stelekit/commit/b479bca311748df3290737d35a7b9bb5e2b89112))


### Performance Improvements

* **db:** mmap_size PRAGMA, JVM PRAGMA parity, covering indexes for hot block queries ([#104](https://github.com/tstapler/stelekit/issues/104)) ([5cfb694](https://github.com/tstapler/stelekit/commit/5cfb69499c9007069f16aa15813cbb06b6b82f0f))

## [0.30.1](https://github.com/tstapler/stelekit/compare/v0.30.0...v0.30.1) (2026-05-28)


### Bug Fixes

* **homebrew:** remove invalid quarantine stanza from cask definition ([b6a13b6](https://github.com/tstapler/stelekit/commit/b6a13b646d81f79bb7b9362f9173a5c742d33e02))

## [0.30.0](https://github.com/tstapler/stelekit/compare/v0.29.0...v0.30.0) (2026-05-27)


### Features

* **perf:** wire editor_input histogram and add SQL Stats dashboard tab ([e59697e](https://github.com/tstapler/stelekit/commit/e59697e34b05bd4ea51e20b0d7f7211d0bda1828))


### Bug Fixes

* **lint:** add explicit color to Text inside dynamic-background Surface ([6309871](https://github.com/tstapler/stelekit/commit/6309871b825be9199f35f028cf591bcb8396a2a7))

## [0.29.0](https://github.com/tstapler/stelekit/compare/v0.28.1...v0.29.0) (2026-05-27)


### Features

* **perf:** dynamic histogram dashboard — shows all recorded operations ([4e1d292](https://github.com/tstapler/stelekit/commit/4e1d2928ec28571f38943c8605c6fda0f44ea12c))
* **perf:** EXPLAIN QUERY PLAN dashboard tab ([03bd38e](https://github.com/tstapler/stelekit/commit/03bd38e83c6c55ad18d7a9373685871768e7abe5))


### Bug Fixes

* **android:** disable LogDetector in androidApp and raise Metaspace limit ([f78312c](https://github.com/tstapler/stelekit/commit/f78312c61c3ab1b36ffba7bf19defe7e7f6551c4))
* **android:** disable LogDetector lint rules to prevent Metaspace OOM ([4b4f7a0](https://github.com/tstapler/stelekit/commit/4b4f7a05bbe3b5e90d7985e915178d2a8ee65a3b))
* **perf:** wire histogramWriter into GraphLoader so graph_load is recorded ([71e4600](https://github.com/tstapler/stelekit/commit/71e460058367aaafee50f778450ceabc150f9e2d))
* **search:** prevent Space key from dismissing the search dialog ([#99](https://github.com/tstapler/stelekit/issues/99)) ([d83d343](https://github.com/tstapler/stelekit/commit/d83d34336a2d5304df0c69659ede2f38049ed3f3))

## [0.28.1](https://github.com/tstapler/stelekit/compare/v0.28.0...v0.28.1) (2026-05-27)


### Bug Fixes

* **editor:** serialize structural block ops through DatabaseWriteActor ([#97](https://github.com/tstapler/stelekit/issues/97)) ([ab4e924](https://github.com/tstapler/stelekit/commit/ab4e924a923f9af92ceed793f2aa2b48e496bbed))
* **images:** restore correct aspect ratio and add fullscreen lightbox ([#100](https://github.com/tstapler/stelekit/issues/100)) ([4ac845d](https://github.com/tstapler/stelekit/commit/4ac845d7c4120980e0395b4b580e05581e07a9be))
* **perf:** resolve empty saved spans and OTel desync on reinitialisation ([#95](https://github.com/tstapler/stelekit/issues/95)) ([c61502a](https://github.com/tstapler/stelekit/commit/c61502a3265cc17c8090eb181a48a5fb9bb2cfaf))
* **ui:** fix table dark-mode theming; add UnthemedTextInBackgroundContainer lint rule ([#98](https://github.com/tstapler/stelekit/issues/98)) ([be1652e](https://github.com/tstapler/stelekit/commit/be1652e64249d510b20a63c90cd1b4614de6ec85))

## [0.28.0](https://github.com/tstapler/stelekit/compare/v0.27.1...v0.28.0) (2026-05-24)


### Features

* **git:** wire git UI — sync badge, setup wizard, conflict dialog ([5cdb732](https://github.com/tstapler/stelekit/commit/5cdb732de6fa975e9143d540e74388f581fa7f49))


### Bug Fixes

* **ci:** resolve Benchmark config-cache crash and F-Droid repo-icon path ([ddc1356](https://github.com/tstapler/stelekit/commit/ddc13569b59eef67afa7574b3db26674fd5ef346))
* **ci:** resolve detekt ComplexCondition and config-cache failures ([640de97](https://github.com/tstapler/stelekit/commit/640de97916e7b49c1a95ab6a8b8a96605b5d27e9))
* **fdroid:** add app icon and fastlane metadata to fix F-Droid listing ([85b1684](https://github.com/tstapler/stelekit/commit/85b1684e1d0e15b25129f5e776f4db3ae601735e))
* **fdroid:** set DEMO_AVAILABLE when building site, bump archive_older to 5 ([b4d13dd](https://github.com/tstapler/stelekit/commit/b4d13ddc0c10dfc9ff8928dec57fb4ae0d66853b))

## [0.27.1](https://github.com/tstapler/stelekit/compare/v0.27.0...v0.27.1) (2026-05-24)


### Bug Fixes

* **ci:** increase Metaspace to 1g for Android release build ([2b99076](https://github.com/tstapler/stelekit/commit/2b99076435f1bdebc581a571b50cfa1fbe417b3f))

## [0.27.0](https://github.com/tstapler/stelekit/compare/v0.26.4...v0.27.0) (2026-05-23)


### Features

* **android,vault:** wire Android OTel/Git/WorkManager, add vault settings UI ([b2bcb9f](https://github.com/tstapler/stelekit/commit/b2bcb9fb7792f7f19a95c31452c0ff2feed57466))
* **perf:** on-demand span capture, GZIP archive, and live performance dashboard ([#92](https://github.com/tstapler/stelekit/issues/92)) ([afb7b4d](https://github.com/tstapler/stelekit/commit/afb7b4dd6450260ce9345625569cacb7d3b95117))
* **search:** progressive page→block results with loading indicator ([93aa386](https://github.com/tstapler/stelekit/commit/93aa3868a72299f0fd4ef2400489fcf1d00c0bb2))


### Bug Fixes

* **images:** render Logseq size-hint images as actual images ([130fdb5](https://github.com/tstapler/stelekit/commit/130fdb5fdd8d9394f528c36487a1262e89eff596))
* **search:** update tests to use .last() for progressive search flow ([a3995a8](https://github.com/tstapler/stelekit/commit/a3995a8fd368f22887f70ed111bfce32f4ee5afb))

## [0.26.4](https://github.com/tstapler/stelekit/compare/v0.26.3...v0.26.4) (2026-05-21)


### Bug Fixes

* **android:** eliminate Initializing… permanent hang on large libraries ([9437abf](https://github.com/tstapler/stelekit/commit/9437abf45e73163a7633af6c7fbfc5ae42d136dc))
* **wasm:** remove @Volatile from commonMain — not available on Wasm/JS ([908822a](https://github.com/tstapler/stelekit/commit/908822a20061704f554365c47ed0f0693a25ed0f))

## [0.26.3](https://github.com/tstapler/stelekit/compare/v0.26.2...v0.26.3) (2026-05-21)


### Bug Fixes

* **android:** remove runBlocking from Application.onCreate and switchGraph ([46c9db1](https://github.com/tstapler/stelekit/commit/46c9db1564699e0902426882f993310e01fcb5bc))
* **detekt:** rethrow CancellationException in switchGraph deviceInfo catch ([57d3ff2](https://github.com/tstapler/stelekit/commit/57d3ff222c0f75870941668f5826a68381e36943))

## [0.26.2](https://github.com/tstapler/stelekit/compare/v0.26.1...v0.26.2) (2026-05-21)


### Bug Fixes

* **android:** remove runBlocking from Application.onCreate and switchGraph ([46c9db1](https://github.com/tstapler/stelekit/commit/46c9db1564699e0902426882f993310e01fcb5bc))
* **release:** generate icon.icns via Bazel genrule on macOS CI ([8c4dd7b](https://github.com/tstapler/stelekit/commit/8c4dd7b1bfdb47f83bafb2991c328518c686faf3))

## [0.26.1](https://github.com/tstapler/stelekit/compare/v0.26.0...v0.26.1) (2026-05-20)


### Bug Fixes

* **ui:** add border, column dividers, and header background to TableBlock ([c3f55ac](https://github.com/tstapler/stelekit/commit/c3f55ac7dd2572f7947914b50efe73a700120860))
* **ui:** move clickable after clip in TableBlock modifier chain ([a9e0aea](https://github.com/tstapler/stelekit/commit/a9e0aeafcd14376d214ebeff36ffb75afff53068))

## [0.26.0](https://github.com/tstapler/stelekit/compare/v0.25.0...v0.26.0) (2026-05-19)


### Features

* **android/test:** add StrictModeRule to catch main-thread disk I/O in instrumented tests ([0aebddc](https://github.com/tstapler/stelekit/commit/0aebddccdb46b719d448e2303b2177c195bb7bda))
* **image-meter:** native photo annotation with scaled measurements ([#85](https://github.com/tstapler/stelekit/issues/85)) ([64dca6d](https://github.com/tstapler/stelekit/commit/64dca6da44ccf660415fbe403f60ef17427c353f))
* **images:** image attachment, inline rendering, and Wayback Machine archiving ([#83](https://github.com/tstapler/stelekit/issues/83)) ([20adc0f](https://github.com/tstapler/stelekit/commit/20adc0f9037db2fe23e592e1a4b45877b5fcb0a7))


### Bug Fixes

* **android:** prevent ANR by moving addGraph SAF I/O off the main thread ([9453802](https://github.com/tstapler/stelekit/commit/9453802a07560af4590bdfdd7ea55e1284429923))


### Performance Improvements

* **android:** fix block insert latency — IO dispatcher + optimistic focus ([#84](https://github.com/tstapler/stelekit/issues/84)) ([3af9e5b](https://github.com/tstapler/stelekit/commit/3af9e5be83bffd65320a80673e1198eda2464466))

## [0.25.0](https://github.com/tstapler/stelekit/compare/v0.24.1...v0.25.0) (2026-05-15)


### Features

* **build:** add buildVariant property and macOS bundle config ([117dd8b](https://github.com/tstapler/stelekit/commit/117dd8b58adc1e3df774692742c1a4b7f6d1ba66))
* **clipboard:** add ClipboardBlock and BlockClipboard value objects ([599e8a9](https://github.com/tstapler/stelekit/commit/599e8a901b7d5a8578826579f581677717316238))
* **scripts:** add install-dev.sh for local dev build install ([e203f8d](https://github.com/tstapler/stelekit/commit/e203f8d6bd5f7490896b56ff5a53c35d89d6a04d))


### Bug Fixes

* **ci:** run benchmark jobs on push to main, not just non-draft PRs ([a197da8](https://github.com/tstapler/stelekit/commit/a197da8d13e4fa6803c36a32c4321ccef53075b3))
* **homebrew:** use quarantine false to bypass Gatekeeper on unsigned app ([be54852](https://github.com/tstapler/stelekit/commit/be54852944c518bab7c7a2634ee154169fc7ec78))
* **search:** resolve all 8 detekt linting failures from CI ([5e1d186](https://github.com/tstapler/stelekit/commit/5e1d186f47720b6958d55b5e47a3a36104f26d7f))
* **ui:** resolve unresolved reference 'modifier' in SearchResultRow ([1a6aa05](https://github.com/tstapler/stelekit/commit/1a6aa05a7d08883a6cad7578e4704460ca0c8c05))

## [0.24.1](https://github.com/tstapler/stelekit/compare/v0.24.0...v0.24.1) (2026-05-14)


### Bug Fixes

* **wasm/db/bench:** sqlite-wasm npm version, backlink_count migration repair, benchmark infra ([#79](https://github.com/tstapler/stelekit/issues/79)) ([9b5b383](https://github.com/tstapler/stelekit/commit/9b5b38368696ecf3cca4728c270695d5a1d2a866))

## [0.24.0](https://github.com/tstapler/stelekit/compare/v0.23.0...v0.24.0) (2026-05-12)


### Features

* **security:** paranoid mode with LUKS2-style keyslots and hidden volumes ([#73](https://github.com/tstapler/stelekit/issues/73)) ([574da4e](https://github.com/tstapler/stelekit/commit/574da4e4c8919e6a6292287472b8b022758c55a9))


### Bug Fixes

* **perf:** fix slow block creation at bottom of journal on Android (BUG-008) ([#78](https://github.com/tstapler/stelekit/issues/78)) ([639c3c3](https://github.com/tstapler/stelekit/commit/639c3c3b99d9199bd751853d2fe4d192c649446c))
* **wasm:** use [@sqlite](https://github.com/sqlite).org/sqlite-wasm 3.46.1-build1 (bare 3.46.1 not on npm) ([7a00909](https://github.com/tstapler/stelekit/commit/7a00909bdef52a920efd65d038de98bbadad70f9))

## [0.23.0](https://github.com/tstapler/stelekit/compare/v0.22.1...v0.23.0) (2026-05-08)


### Features

* **web:** OPFS-backed SQLite driver + local dev script ([#74](https://github.com/tstapler/stelekit/issues/74)) ([22516f5](https://github.com/tstapler/stelekit/commit/22516f54b3d2ce061c017cda2d97c65edf2d32bc))

## [0.22.1](https://github.com/tstapler/stelekit/compare/v0.22.0...v0.22.1) (2026-05-04)


### Bug Fixes

* **build:** lower jvmToolchain from 25 to 21 to match CI runtime ([aac9538](https://github.com/tstapler/stelekit/commit/aac953819efd913f2aa9b8b7a29ee2610022aee6))
* **ci:** add always() guards to release jobs for workflow_dispatch ([63fcb45](https://github.com/tstapler/stelekit/commit/63fcb45377d44e566fe4d72e52e5a20153f3113a))

## [0.22.0](https://github.com/tstapler/stelekit/compare/v0.21.0...v0.22.0) (2026-05-04)


### Features

* **search:** two-panel layout, FTS performance, precomputed backlink counts ([#70](https://github.com/tstapler/stelekit/issues/70)) ([651d006](https://github.com/tstapler/stelekit/commit/651d0061857556e52bd825a28b2377df2820ce4d))


### Bug Fixes

* **lint:** use mutableIntStateOf for selectedTab in ReferencesPanel ([dec72d3](https://github.com/tstapler/stelekit/commit/dec72d302ae72c5ecbc4e6871df8e1772c28a877))

## [0.21.0](https://github.com/tstapler/stelekit/compare/v0.20.0...v0.21.0) (2026-05-03)


### Features

* **git:** two-way git sync with in-app conflict resolution ([#63](https://github.com/tstapler/stelekit/issues/63)) ([7269c4e](https://github.com/tstapler/stelekit/commit/7269c4eea6abf6ca41ef1d6120c2058405cde33a))


### Bug Fixes

* remove hardcoded local JDK path from gradle.properties ([#69](https://github.com/tstapler/stelekit/issues/69)) ([ca27eda](https://github.com/tstapler/stelekit/commit/ca27eda1b6615ae7cb5913dc64ac9643ab047335))

## [0.20.0](https://github.com/tstapler/stelekit/compare/v0.19.4...v0.20.0) (2026-05-03)


### Features

* **ui:** add Unlinked Mentions tab to ReferencesPanel ([53ac786](https://github.com/tstapler/stelekit/commit/53ac78682e7e1ad560f432cb8ff2f2f03a9af2cb))
* **voice:** rich markdown formatting, transcript pages, current-page insertion, UX improvements ([#66](https://github.com/tstapler/stelekit/issues/66)) ([8155563](https://github.com/tstapler/stelekit/commit/8155563fbe10279d30554b7433a6f744978dbeab))

## [0.19.4](https://github.com/tstapler/stelekit/compare/v0.19.3...v0.19.4) (2026-05-03)


### Bug Fixes

* rethrow CancellationException in loadJournalsImmediate ([#62](https://github.com/tstapler/stelekit/issues/62)) ([222a638](https://github.com/tstapler/stelekit/commit/222a63831095cb1ecde6fa4301f1c585701eb8a6))
* **voice:** fix on-device STT always falling back to Whisper on Android ([#64](https://github.com/tstapler/stelekit/issues/64)) ([2f778ef](https://github.com/tstapler/stelekit/commit/2f778ef866350fb8a29e695a884f7e8644ca20af))

## [0.19.3](https://github.com/tstapler/stelekit/compare/v0.19.2...v0.19.3) (2026-05-01)


### Bug Fixes

* address Copilot review comments ([d297890](https://github.com/tstapler/stelekit/commit/d297890ba79162a46351d283c07a6594b13fd029))
* **bench:** move FileProvider to kmp androidMain so test APK gets correct authority ([3704288](https://github.com/tstapler/stelekit/commit/37042881b6d9ac494a99874aaa148b0d35c4bb73))


### Performance Improvements

* **android:** PRAGMA tuning, MEDIUM benchmark, SAF I/O overhead test ([52ee431](https://github.com/tstapler/stelekit/commit/52ee43118e260987a9eb9930f3179a4027c4e00f))
* **android:** SAF performance — race condition fix, DocumentFile elimination, lazy Phase 3 ([574c14a](https://github.com/tstapler/stelekit/commit/574c14a64f288e056882c19e9bfd8aaf6db5b5de))
* **android:** SAF performance stories 1-3 ([d2ab252](https://github.com/tstapler/stelekit/commit/d2ab2521814112d3f3aa784c4222978bf3970edd))
* **android:** SAF shadow copy eliminates Binder IPC for Phase 3 reads ([e26fa89](https://github.com/tstapler/stelekit/commit/e26fa89103b69ce496c7843edbbd98622d8aae8b))

## [0.19.2](https://github.com/tstapler/stelekit/compare/v0.19.1...v0.19.2) (2026-04-29)


### Bug Fixes

* **wasm:** fix wasmJs compilation errors breaking GitHub Pages deploy ([bde6814](https://github.com/tstapler/stelekit/commit/bde681481adf15a9c429b6a9b29c7eeb4cd3619c))

## [0.19.1](https://github.com/tstapler/stelekit/compare/v0.19.0...v0.19.1) (2026-04-28)


### Bug Fixes

* **android:** defer sanitizeDirectory off startup critical path; add native file pickers for export ([453f75c](https://github.com/tstapler/stelekit/commit/453f75c7563374ea1305b3f577ed132213b2b833))

## [0.19.0](https://github.com/tstapler/stelekit/compare/v0.18.1...v0.19.0) (2026-04-28)


### Features

* **homebrew:** add Casks/stelekit.rb for proper macOS GUI install ([afd2613](https://github.com/tstapler/stelekit/commit/afd26136a4b1f04b38b69a5e8eee2bbc9afe5600))


### Bug Fixes

* **homebrew:** symlink SteleKit.app to ~/Applications so it appears in Finder/Launchpad ([b006a51](https://github.com/tstapler/stelekit/commit/b006a51d508e17f79661713659b38f3014d48f4c))

## [0.18.1](https://github.com/tstapler/stelekit/compare/v0.18.0...v0.18.1) (2026-04-28)


### Bug Fixes

* **journals:** fix journals showing Untitled, missing today's journal, and Claude API response deserialization ([16d2fc7](https://github.com/tstapler/stelekit/commit/16d2fc7cb7ff16cb65fb8f1e877ffefa6ee776a3))

## [0.18.0](https://github.com/tstapler/stelekit/compare/v0.17.0...v0.18.0) (2026-04-28)


### Features

* **search:** visit-recency ranking, exact-title guarantee, FTS repair, and latency benchmarks ([#52](https://github.com/tstapler/stelekit/issues/52)) ([86da88e](https://github.com/tstapler/stelekit/commit/86da88e58416880fa58c7fdeccf5890937a208e0))


### Bug Fixes

* **ci:** repair pages workflow so the site actually deploys ([#53](https://github.com/tstapler/stelekit/issues/53)) ([782448b](https://github.com/tstapler/stelekit/commit/782448bcc0fb0054721f0b6a54c24110336aac5a))

## [0.17.0](https://github.com/tstapler/stelekit/compare/v0.16.3...v0.17.0) (2026-04-27)


### Features

* **editor:** Cmd+K with selected text opens search pre-filled ([412e055](https://github.com/tstapler/stelekit/commit/412e0559f0dd405e52d33d84aeedf51026812334))


### Bug Fixes

* **detekt:** add LocalOpenSearchWithText and GraphLoader pageUuid to baseline ([0c888fa](https://github.com/tstapler/stelekit/commit/0c888fabbeff051c0428baf27a3bb6f80cbfad2d))
* **editor:** Cmd+K only consumes for link wrap when text is selected ([602c783](https://github.com/tstapler/stelekit/commit/602c7835bcda7f498dd0d70e8bffecdba56adefa))

## [0.16.3](https://github.com/tstapler/stelekit/compare/v0.16.2...v0.16.3) (2026-04-27)


### Bug Fixes

* **startup:** track warm reconcile job in backgroundIndexJob ([833296a](https://github.com/tstapler/stelekit/commit/833296a6620b0cf6322dd16ae007486952442d8a))
* **writer:** surface writeFile exceptions and fix misleading success log ([ca898c7](https://github.com/tstapler/stelekit/commit/ca898c77098c992f877fcaa75f3cd7ea26008ab1))

## [0.16.2](https://github.com/tstapler/stelekit/compare/v0.16.1...v0.16.2) (2026-04-27)


### Performance Improvements

* **android:** fix 27s startup, wrong SAF directory creation, and memory pressure ([fe94e7d](https://github.com/tstapler/stelekit/commit/fe94e7d0d48ebcc7e4b84c3ecedf0bc0490ccda8))
* **cache:** don't populate page caches during bulk background indexing ([f8a9c10](https://github.com/tstapler/stelekit/commit/f8a9c106bfa31b473afd279ae6d8799c5b177404))
* **startup:** warm-start fast path in loadGraphProgressive + Arrow docs ([e251ada](https://github.com/tstapler/stelekit/commit/e251adade93eee5b58b0eac73eb521cad6f7425c))

## [0.16.1](https://github.com/tstapler/stelekit/compare/v0.16.0...v0.16.1) (2026-04-27)


### Bug Fixes

* **ux:** surface live logs on all loading screens ([f1d7de5](https://github.com/tstapler/stelekit/commit/f1d7de5940bf68e3153abc30fc92cc960f3221e8))

## [0.16.0](https://github.com/tstapler/stelekit/compare/v0.15.0...v0.16.0) (2026-04-27)


### Features

* **arrow:** full Arrow 2.x integration — typed errors, optics, saga, and resilience ([016bdf5](https://github.com/tstapler/stelekit/commit/016bdf532dc93e322e2e91e3585f49d3549ff730))


### Bug Fixes

* **build:** resolve Either/Result type mismatches after merging main ([1103a14](https://github.com/tstapler/stelekit/commit/1103a14fdeb5a301397f58bcb34402addacc6841))

## [0.15.0](https://github.com/tstapler/stelekit/compare/v0.14.0...v0.15.0) (2026-04-27)


### Features

* **android:** add emulator smoke tests and Roborazzi screenshot tests ([9eaa880](https://github.com/tstapler/stelekit/commit/9eaa88030d40f40fea6e651882898f91a3ad2ccc))
* **android:** defense-in-depth quality layer for SAF permissions and loading state ([8ce5db1](https://github.com/tstapler/stelekit/commit/8ce5db122de758df0ab41c6e29e143a3cc29647b))
* **perf:** BlockHound, LRU cache, query-plan CI gate, pg_stat_statements analogue, CPU flamegraphs ([d782dfb](https://github.com/tstapler/stelekit/commit/d782dfbecc5c92a50a4cc6f0dcdbfe0d5b6ed47c))
* **tools:** replace flamegraph.pl with committed Kotlin implementation ([30828de](https://github.com/tstapler/stelekit/commit/30828de8ad857003cdf325ec92f5ceb406f6e16e))


### Bug Fixes

* **android:** use fully-qualified SteleKitApplication name in manifest ([1317782](https://github.com/tstapler/stelekit/commit/1317782492c4e982309d303f6a9a5b7591240b42))
* **ci:** restore upload-artifact@v7, remove perl guard from local script ([1d67b49](https://github.com/tstapler/stelekit/commit/1d67b491ad4f1c8e18f700a50df66b2bc7e008f6))
* **ci:** switch Roborazzi to record mode — goldens differ across machines ([5b88085](https://github.com/tstapler/stelekit/commit/5b880851e7d69529d6766bb7a44e70b43327d389))
* **perf+ci:** eliminate GC pressure from QueryStatsCollector, fix benchmark CI ([6ea1b54](https://github.com/tstapler/stelekit/commit/6ea1b54a5be7b1c437e3cdfb6da0600787b5aa35))
* **test:** broaden TC-E2E-002 to cover onboarding and recovery screens ([07351bc](https://github.com/tstapler/stelekit/commit/07351bc48cd737833c4a242e5f1cf5a558f1ec3d))
* **test:** change isFullyLoaded default to false to fix race in loading test ([7c467eb](https://github.com/tstapler/stelekit/commit/7c467ebf2fe6811a4b4bfe89b52b3535b77243b8))
* **tools/flamegraph:** set workingDir to repo root so relative paths resolve ([714a4a0](https://github.com/tstapler/stelekit/commit/714a4a0ccf06c94428b84efc9e49df05aadfb16d))


### Performance Improvements

* **instrumentation:** cache parseSql by identifier; benchmark % change + direction ([ea4236e](https://github.com/tstapler/stelekit/commit/ea4236ec9355d218c3c4bda70da66c5075314429))

## [0.14.0](https://github.com/tstapler/stelekit/compare/v0.13.0...v0.14.0) (2026-04-26)


### Features

* **android:** widget, tile, and share-sheet capture entry points ([e8394ae](https://github.com/tstapler/stelekit/commit/e8394ae18b4d2e89fa87b948df9f195b03903f1e))


### Bug Fixes

* **bench:** fix pageCount=0 in PR comments and clarify benchmark titles ([c66d0b7](https://github.com/tstapler/stelekit/commit/c66d0b79c84f9447337a34ee98e37226d96feacf))
* **ci:** pull --rebase before push in benchmark workflows ([1979f4f](https://github.com/tstapler/stelekit/commit/1979f4f2497fea7719d564c21a39c4b090c66204))
* **ci:** remove stray conflict marker from benchmark.yml ([a61a6d7](https://github.com/tstapler/stelekit/commit/a61a6d761ab280b9b21d57f1939176f369b29da3))
* **ios:** replace String.format() with KMP-safe formatting helpers ([d4853d0](https://github.com/tstapler/stelekit/commit/d4853d0fe6dc51f6ab8576527b00827d6dcfe891))
* **test:** make loadGraph set isFullyLoaded=false synchronously ([038637a](https://github.com/tstapler/stelekit/commit/038637a5d0c0006c26164d82196def75a9425394))

## [0.13.0](https://github.com/tstapler/stelekit/compare/v0.12.0...v0.13.0) (2026-04-26)


### Features

* **db:** enforce @DirectRepositoryWrite on SpanRepository write methods ([768d616](https://github.com/tstapler/stelekit/commit/768d61690d3ae2fb0fe9bc0c7213aa4314a681a7))
* **detekt:** rule enforcing @DirectRepositoryWrite on all *Repository write methods ([f645a9a](https://github.com/tstapler/stelekit/commit/f645a9ad39a4dd4230ff2f27f446037593ab0d94))
* **detekt:** rule enforcing @DirectRepositoryWrite on all *Repository write methods ([c3a20c9](https://github.com/tstapler/stelekit/commit/c3a20c9f81e9bee2d2a941a6c9e27e6376c88037))


### Bug Fixes

* **desktop:** resolve SQLITE_BUSY and WindowInsets crash on startup ([f081157](https://github.com/tstapler/stelekit/commit/f0811574ea8e1028583655785e6bb6d7549b1756))
* **desktop:** resolve SQLITE_BUSY and WindowInsets crash on startup ([7b93052](https://github.com/tstapler/stelekit/commit/7b93052f8aaab5f3655f14b552834f7f6bb1c72b))
* **fdroid:** enforce latest version, add metadata, replace placeholder icons ([#42](https://github.com/tstapler/stelekit/issues/42)) ([cbc41ff](https://github.com/tstapler/stelekit/commit/cbc41ff9f39bb27f082c39bc795f8e8e1b3d23cb))

## [0.12.0](https://github.com/tstapler/stelekit/compare/v0.11.0...v0.12.0) (2026-04-26)


### Features

* **android/voice:** on-device STT and LLM via SpeechRecognizer + Gemini Nano ([#27](https://github.com/tstapler/stelekit/issues/27)) ([a275dbe](https://github.com/tstapler/stelekit/commit/a275dbe912fa5838f3715f44d9ed5115a27eb931))

## [0.11.0](https://github.com/tstapler/stelekit/compare/v0.10.0...v0.11.0) (2026-04-26)


### Features

* **android:** extract Application class and share GraphManager across process lifecycle ([0e7915e](https://github.com/tstapler/stelekit/commit/0e7915e95a34f214ba9e3a19906e8a051b19fa24))


### Bug Fixes

* **search:** create-page in link picker now inserts link and appears first ([2a85c6d](https://github.com/tstapler/stelekit/commit/2a85c6dc176324feaf50df0179ca646ac15f2000))


## [0.10.0](https://github.com/tstapler/stelekit/compare/v0.9.5...v0.10.0) (2026-04-25)


### Features

* **fdroid:** fix repo version history and show version in Settings ([#33](https://github.com/tstapler/stelekit/issues/33)) ([9bb8a77](https://github.com/tstapler/stelekit/commit/9bb8a773b966cd7f79cf4c0a764a73cfb0b918b9))

## [0.9.5](https://github.com/tstapler/stelekit/compare/v0.9.4...v0.9.5) (2026-04-25)


### Bug Fixes

* **resilience:** fix loading screen hang + isolate test settings ([dc1b51b](https://github.com/tstapler/stelekit/commit/dc1b51be926992ca348b9958d15f4721acb98bd9))


### Performance Improvements

* **android:** decompose Phase 3 chunk writes to allow HIGH-priority preemption ([#26](https://github.com/tstapler/stelekit/issues/26)) ([b5a51ab](https://github.com/tstapler/stelekit/commit/b5a51ab82e52b38ceb98662412956be692114803))

## [0.9.4](https://github.com/tstapler/stelekit/compare/v0.9.3...v0.9.4) (2026-04-24)


### Bug Fixes

* **cache:** rename LruCache → SteleLruCache to bypass K2 compiler bug ([ea70c86](https://github.com/tstapler/stelekit/commit/ea70c865aa8765d4c394304101e94b563dca7b2f))

## [0.9.3](https://github.com/tstapler/stelekit/compare/v0.9.2...v0.9.3) (2026-04-24)


### Bug Fixes

* **cache:** replace coroutine Mutex with synchronized in LruCache ([17345e4](https://github.com/tstapler/stelekit/commit/17345e46528fb5e89243f5bee7c6b57e4655b9dc))

## [0.9.2](https://github.com/tstapler/stelekit/compare/v0.9.1...v0.9.2) (2026-04-23)


### Bug Fixes

* **cache:** strengthen LruCache.class workaround for Linux CI ([59ae017](https://github.com/tstapler/stelekit/commit/59ae01737e0761cbc5f88dc913b2e798d771276b))

## [0.9.1](https://github.com/tstapler/stelekit/compare/v0.9.0...v0.9.1) (2026-04-23)


### Bug Fixes

* **cache:** work around Kotlin 2.3.10 K2 compiler bug in LruCache ([ba30932](https://github.com/tstapler/stelekit/commit/ba309320c4110970a5795b3325f0763324ed408d))

## [0.9.0](https://github.com/tstapler/stelekit/compare/v0.8.1...v0.9.0) (2026-04-23)


### Features

* **observability:** comprehensive instrumentation, SLO monitoring, and perf export ([a9770de](https://github.com/tstapler/stelekit/commit/a9770de16026a95bc7d7ef28b7dc839df7f8070a))
* **search:** AND semantics, field boosting, recency + graph distance ranking ([#22](https://github.com/tstapler/stelekit/issues/22)) ([8d23437](https://github.com/tstapler/stelekit/commit/8d2343751450d7c37098c8375a628a5564aa56c0))


### Bug Fixes

* **sync:** prevent data-loss races on mobile reload and external conflict handling ([#21](https://github.com/tstapler/stelekit/issues/21)) ([105928d](https://github.com/tstapler/stelekit/commit/105928d782b9d775ddb4a142206b41474f92c5bb))

## [0.8.1](https://github.com/tstapler/stelekit/compare/v0.8.0...v0.8.1) (2026-04-22)


### Bug Fixes

* **macos:** use Homebrew openjdk and clean build for macOS 26 compat ([#18](https://github.com/tstapler/stelekit/issues/18)) ([d90968d](https://github.com/tstapler/stelekit/commit/d90968d94e202f5cdf705a36ef8eafec618239c8))

## [0.8.0](https://github.com/tstapler/stelekit/compare/v0.7.1...v0.8.0) (2026-04-22)


### Features

* **cache:** add LruCache, RequestCoalescer, and platform-aware cache sizing ([05e982a](https://github.com/tstapler/stelekit/commit/05e982ac56ef5683bf1ee3c96b275ea428284537))
* **ci:** generate flamegraph PNG and embed it inline in benchmark PR comment ([7425ee8](https://github.com/tstapler/stelekit/commit/7425ee8ce151e89081aef3af0e50f89dcc8ee7ce))
* **ci:** upload flamegraph PNG via GitHub uploads API instead of repo commit ([d4ead21](https://github.com/tstapler/stelekit/commit/d4ead21083aef83e17af0f1f574fcc4e36f37042))
* **db:** add priority channels and bulk SavePages to DatabaseWriteActor ([c9dee34](https://github.com/tstapler/stelekit/commit/c9dee34f0deaa5453593a12b20bec316b1ee3c3d))
* **db:** add spans table to schema and extend migration infrastructure ([c216f0f](https://github.com/tstapler/stelekit/commit/c216f0fd7c98cf3202d262c229aad68f39580bf8))
* **db:** enforce all SQL writes through @DirectSqlWrite + RestrictedDatabaseQueries ([7a880d1](https://github.com/tstapler/stelekit/commit/7a880d12908324490d10654d853b5cd88952dd92))
* **performance:** add OpenTelemetry tracing, JFR benchmarks, and frame metrics ([5e55e1a](https://github.com/tstapler/stelekit/commit/5e55e1afd5767dfc0ea8298d8315b20ddd3dd015))
* **repository:** savePages bulk write, page LRU cache, block domain model cache ([0f31ee0](https://github.com/tstapler/stelekit/commit/0f31ee0ab544b96b62cf969085862851b29685ae))
* **ui:** add rename-page to command palette ([f898fff](https://github.com/tstapler/stelekit/commit/f898fff2c5af43cb198fd4d2b32bd1295458a0a5))
* **ui:** expand performance dashboard and wire OTel into compose layer ([ed045f4](https://github.com/tstapler/stelekit/commit/ed045f40d1cc85ca5daa12c8db889bb114499a63))


### Performance Improvements

* **db:** add pooled JDBC SQLite driver and PlatformDispatcher.DB abstraction ([e4001e9](https://github.com/tstapler/stelekit/commit/e4001e9600e8b38f448550fa6f56a5aa586926ee))
* **graph-loader:** bulk chunk writes, skip-unchanged pages, single-pass mtime scan ([a6261cb](https://github.com/tstapler/stelekit/commit/a6261cbe4ce2a39361b3b781584ed4cfa30829cf))

## [0.7.1](https://github.com/tstapler/stelekit/compare/v0.7.0...v0.7.1) (2026-04-20)


### Bug Fixes

* **android:** fix graph directory not found and write failures for sub-directory SAF paths ([4e42f5f](https://github.com/tstapler/stelekit/commit/4e42f5f381cb35c2c348a3ef26eb645077f6a2ee))
* **db:** DatabaseWriteActor owns its scope, survives graph switch ([51045d1](https://github.com/tstapler/stelekit/commit/51045d168c3e0d9baa6f6c9d7343d40c2db1a233))
* **db:** remove scope param, recover from unexpected exceptions in actor loop ([53cb69b](https://github.com/tstapler/stelekit/commit/53cb69b128321ea122ae953cc6fec66783e8d1cf))

## [0.7.0](https://github.com/tstapler/stelekit/compare/v0.6.0...v0.7.0) (2026-04-20)


### Features

* **site:** apply stone brand palette, fix copy, replace emoji icons, brand favicon ([257e82c](https://github.com/tstapler/stelekit/commit/257e82c374462507b2c1829d9031f2d1f6dc6826))


### Bug Fixes

* **android:** fix hasStoragePermission=false after SAF folder pick for sub-directory paths ([c711e85](https://github.com/tstapler/stelekit/commit/c711e85ccd35b24839fe16758f428e0e8f4f5cb2))
* **brew:** copy desktop entry to user share dir on Linux install ([cf0c8af](https://github.com/tstapler/stelekit/commit/cf0c8af858d7028f3bcd1e15561c477fec6e698f))

## [0.6.0](https://github.com/tstapler/stelekit/compare/v0.5.0...v0.6.0) (2026-04-20)


### Features

* **site:** apply brand palette, add logo, add F-Droid install instructions ([d3f9bcf](https://github.com/tstapler/stelekit/commit/d3f9bcf3c0c9c5d68077f304c58ef681b82fc790))


### Bug Fixes

* **android:** fix permission recovery — spinner forever, silent failures, no logs ([5a9feae](https://github.com/tstapler/stelekit/commit/5a9feae1e576e06d15166231a327dbf19e4c9a8c))
* **brew:** fix Homebrew tap, centralize install docs, add README sync CI ([#14](https://github.com/tstapler/stelekit/issues/14)) ([8665537](https://github.com/tstapler/stelekit/commit/86655378490e4f2cb5544676d209ddd914e78338))
* **fdroid:** install fdroidserver via pip to fix androguard API 36 parse error ([f5fe954](https://github.com/tstapler/stelekit/commit/f5fe954ff073b22d0a2e4f2d56ea78af1861f5ec))
* **release:** use find instead of glob for artifact upload ([9d3055f](https://github.com/tstapler/stelekit/commit/9d3055f6a602089eb63b9f3d3635877c33c15b33))

## [0.5.0](https://github.com/tstapler/stelekit/compare/v0.4.0...v0.5.0) (2026-04-20)


### Features

* navigate to today's journal on app startup ([#12](https://github.com/tstapler/stelekit/issues/12)) ([262de3c](https://github.com/tstapler/stelekit/commit/262de3c0a64d5c78723452ccbd1915fa815835e6))


### Bug Fixes

* **ci:** fix artifact upload condition — release-please not in needs chain ([aa33116](https://github.com/tstapler/stelekit/commit/aa331160671d4b6b68be7ca8db25b5f9c2c4f851))
* **ci:** fix fdroid workflow race condition, missing permission, Node version ([04a286b](https://github.com/tstapler/stelekit/commit/04a286bb919797c86ec183f3d6e1741f93d756f9))

## [0.4.0](https://github.com/tstapler/stelekit/compare/v0.3.2...v0.4.0) (2026-04-19)


### Features

* add fdroid self-hosted repo workflow and config ([8134007](https://github.com/tstapler/stelekit/commit/8134007bda742662176b26d60438a1c141fcef42))
* add fdroid self-hosted repo workflow and config ([a3768fe](https://github.com/tstapler/stelekit/commit/a3768fe74ad53b2c05b49d6200ac749ab619ac63))
* **voice:** Story 1 — Android voice capture → Whisper STT → journal insert ([815ed32](https://github.com/tstapler/stelekit/commit/815ed32811f086eb0000300a562afd782de57a08))


### Bug Fixes

* **ci:** rebase onto origin/main before Homebrew formula push ([8d92c7f](https://github.com/tstapler/stelekit/commit/8d92c7f676dd30498bf12cf869733e071df6ac58))
* pin Node.js to 24 LTS in pages workflow ([ffa739e](https://github.com/tstapler/stelekit/commit/ffa739ec003ea6fb0c67701e7606605148b18c25))
* **ui:** persist graph path before switchGraph to fix spinner-forever bug ([13cc5ea](https://github.com/tstapler/stelekit/commit/13cc5ea94a48702ab64acad27dccc3955951a256))
* upgrade Node.js to 24 LTS in GitHub Pages workflow ([470df18](https://github.com/tstapler/stelekit/commit/470df18823fe22e1001139f16e7789a47e089b3e))
* upgrade Node.js to lts/* in pages workflow ([4b9790a](https://github.com/tstapler/stelekit/commit/4b9790a40454ca00ddc7a6b35c89229bbfb07290))
* **voice:** fix iOS framework link check — remove JVM-only APIs from commonMain ([5c2437e](https://github.com/tstapler/stelekit/commit/5c2437ead13652b563d8f6dd041cd4dc5737f8c0))

## [0.3.2](https://github.com/tstapler/stelekit/compare/v0.3.1...v0.3.2) (2026-04-19)


### Bug Fixes

* **highlighting:** highlight multi-word unlinked page names in view mode ([e717fed](https://github.com/tstapler/stelekit/commit/e717fedc790aea98ce0c2ba22478a6a9343fa0f3))
* **highlighting:** highlight multi-word unlinked page names in view mode ([ec54c7d](https://github.com/tstapler/stelekit/commit/ec54c7d2fa6d98c4f677ea3d602dbd6c5d4f09cb))

## [0.3.1](https://github.com/tstapler/stelekit/compare/v0.3.0...v0.3.1) (2026-04-19)


### Bug Fixes

* **desktop:** fix JFileChooser crash and add installer/tap integration ([f3eca8f](https://github.com/tstapler/stelekit/commit/f3eca8f145336ddaf51d8dec05473b09019c2d8b))
* **release:** fix SHA256 update to replace existing values not just placeholders ([7fd170c](https://github.com/tstapler/stelekit/commit/7fd170c138c22854bdfc8eba7d2827f3558e64b0))
* **release:** prepend download table to Release Please changelog ([b0e0c3e](https://github.com/tstapler/stelekit/commit/b0e0c3e64c03f4486c7dd28ba36ff803789864c1))
* **release:** trigger on release event instead of tag push ([838aad2](https://github.com/tstapler/stelekit/commit/838aad2e850689ee1fc3102ad9dfcca2e4999cf0))

## [0.3.0](https://github.com/tstapler/stelekit/compare/v0.2.0...v0.3.0) (2026-04-19)


### Features

* wasmJs browser demo, Astro/Starlight docs site, and GitHub Pages CI/CD ([4774c51](https://github.com/tstapler/stelekit/commit/4774c5151da66f4c4bbc9b990fc7c99b1bc2a00d))


### Bug Fixes

* address PR review comments ([3867b15](https://github.com/tstapler/stelekit/commit/3867b15e7832e0e65369c033400da256cfbe176c))
* **ci:** revert GraphManager Clock import to kotlin.time.Clock ([56e33e5](https://github.com/tstapler/stelekit/commit/56e33e5ad6b95fb0c9f9b08c9352e958a48d44a0))

## [0.2.0](https://github.com/tstapler/stelekit/compare/v0.1.0...v0.2.0) (2026-04-18)


### Features

* **release:** add RPM, AppImage, and Homebrew tap support ([3915208](https://github.com/tstapler/stelekit/commit/391520846e2fbb7edc96bcbb8c185c7d6bd3e31b))


### Bug Fixes

* **ci:** downgrade Gradle to 8.7 to fix iOS KotlinNativeBundleBuildService error ([ac9ff53](https://github.com/tstapler/stelekit/commit/ac9ff530dc858be6cb5b821e0c86bab262d5a851))
* **ci:** mark iOS CI non-blocking due to two pre-existing failures ([6872bc0](https://github.com/tstapler/stelekit/commit/6872bc05d9ce232e5f557bf09e4cdeacab20cd09))
* **ci:** use compileCommonMainKotlinMetadata to avoid iOS toolchain property error ([c7ec54d](https://github.com/tstapler/stelekit/commit/c7ec54deff0d7a716e3f5a7c1397a0d7bf101559))
* **ci:** work around KotlinNativeBundleBuildService/Gradle 8.8+ incompatibility in iOS CI ([710062e](https://github.com/tstapler/stelekit/commit/710062e80fa1383098c8a6659bbcd043cd56add2))
* **desktop:** include java.sql module in jlink JRE for SQLDelight JDBC ([86ab81a](https://github.com/tstapler/stelekit/commit/86ab81a4afa7c4f47be4d183900c4a70261182eb))
* **journal:** normalize journal page names to underscore format ([d79f8f0](https://github.com/tstapler/stelekit/commit/d79f8f084e2036a59c2333b035679c6a549ef513))
* **journal:** normalize journal page names to underscore format ([c6e7c50](https://github.com/tstapler/stelekit/commit/c6e7c502f6ad8857cc5bae2631213b75392dc886))
* **migration:** preserve block UUIDs and fix iOS CI in journal normalization ([217af1f](https://github.com/tstapler/stelekit/commit/217af1f4faa789ac8bbad2f2dce482941efdd4ae))
* **release:** detect ARCH dynamically via uname -m for AppImage ([c537c4e](https://github.com/tstapler/stelekit/commit/c537c4eced3e59fbd39e25500f7a5e4a7dcbe7b7))
* **release:** fix AppImage desktop integration and icon paths ([1c055c8](https://github.com/tstapler/stelekit/commit/1c055c8187a0c49a4754f460d8788ca729a43f05))
* **release:** set ARCH=x86_64 for appimagetool and fix desktop Categories ([2a9627d](https://github.com/tstapler/stelekit/commit/2a9627dabea3a5b3c139f50158ff38a8b66f7ddd))
