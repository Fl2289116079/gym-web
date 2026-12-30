// 把 @mediapipe/tasks-vision 的 WASM 运行库拷进 public/（PRD 4.18 规则 12：模型与运行库随前端静态资源自托管，
// 不引用 Google 在线地址——国内访问不了）。运行库约 14MB，随依赖安装即可再生，所以不入库：
// dev / build 前各跑一次（package.json 的 dev 脚本与 prebuild 钩子）。
import { copyFileSync, existsSync, mkdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')
const src = join(root, 'node_modules', '@mediapipe', 'tasks-vision', 'wasm')
// FilesetResolver.forVisionTasks(basePath) 固定拼这两个文件名（useModule=false）
const dest = join(root, 'public', 'models', 'mediapipe', 'wasm')

mkdirSync(dest, { recursive: true })
for (const name of ['vision_wasm_internal.js', 'vision_wasm_internal.wasm']) {
  const from = join(src, name)
  if (!existsSync(from)) {
    console.error(`[pose] 找不到 ${from}，请先在 web/ 执行 npm install`)
    process.exit(1)
  }
  copyFileSync(from, join(dest, name))
}
console.log('[pose] 已拷贝 MediaPipe WASM 运行库到 public/models/mediapipe/wasm')
