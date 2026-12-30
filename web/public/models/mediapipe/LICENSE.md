# MediaPipe 姿态识别资源说明

教学演示「照片生成姿势」（PRD 4.18 规则 12）在浏览器本地识别人体姿态，用到两样资源，都随前端静态资源自托管、不引用 Google 在线地址（国内访问不了）：

| 资源 | 来源 | 许可 | 入库 |
| --- | --- | --- | --- |
| `pose_landmarker_full.task` | MediaPipe Pose Landmarker 模型（完整档，9.4MB），取自 https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task | Apache License 2.0 | 是 |
| `wasm/vision_wasm_internal.js` / `.wasm` | npm 包 `@mediapipe/tasks-vision` 自带的 WASM 运行库（约 14MB） | Apache License 2.0 | 否——`scripts/copy-mediapipe-runtime.mjs` 在 dev / build 前从 `node_modules` 拷入 |

照片只在用户浏览器本机内存里处理，不上传服务器；本目录资源仅供浏览器下载后本地推理。
