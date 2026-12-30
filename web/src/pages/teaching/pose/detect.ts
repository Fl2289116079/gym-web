/** 教学演示「照片生成姿势」（v2.8.0，PRD 4.18 规则 12）：浏览器本地人体姿态识别。
 *  MediaPipe Pose Landmarker 只在本模块被用到时才动态加载（独立 chunk，不进主包与本页首屏）；
 *  WASM 运行库与模型随前端静态资源自托管（web/public/models/mediapipe/），不引用 Google 在线地址。
 *  照片只在内存里处理：本模块发起的网络请求只有首次的运行库与模型下载，不携带任何图片数据 */
import type { PoseLandmark } from '../rig'

const WASM_BASE = '/models/mediapipe/wasm'
const MODEL_URL = '/models/mediapipe/pose_landmarker_full.task'
/** 自动转正要试的角度（度，顺时针）：躯干横着的腾空动作转正后识别明显更全（教练照片实测） */
const ROTATIONS = [0, 45, -45, 90, -90]
/** 评分 / 判定用的关键点：双肩肘腕髋膝踝 */
const KEY_INDICES = [11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28]
/** 可见度低于它的关节视为「拿不准」：预览标黄、套用时保持原姿势 */
export const VIS_THRESHOLD = 0.5
/** 其他人平均可见度超出这个值的部分才给角度加分：半身/虚影/背景观众不该把角度带偏 */
const EXTRA_CREDIT_BASE = 0.5
/** 四条肢体的「末端 + 中段」关键点（MediaPipe 下标）：左腕/左肘、右腕/右肘、左踝/左膝、右踝/右膝 */
const LIMB_CHAINS: [number, number][] = [[15, 13], [16, 14], [27, 25], [28, 26]]
/** 两个人的同一处腕 / 踝挨得比「躯干长 × 这个比例」还近，视为在抢同一条肢体 */
const SHARED_LIMB_RATIO = 0.25

type Landmarker = import('@mediapipe/tasks-vision').PoseLandmarker
type MpLandmark = { x: number; y: number; z: number; visibility?: number }

let landmarkerPromise: Promise<Landmarker> | null = null

/** 加载识别器（单例）：首次会下载 WASM 运行库与模型（约 23MB）；GPU 不可用时退回 CPU */
export function loadPoseLandmarker(): Promise<Landmarker> {
  if (!landmarkerPromise) {
    landmarkerPromise = (async () => {
      const vision = await import('@mediapipe/tasks-vision')
      const fileset = await vision.FilesetResolver.forVisionTasks(WASM_BASE)
      const make = (delegate: 'GPU' | 'CPU') =>
        vision.PoseLandmarker.createFromOptions(fileset, {
          baseOptions: { modelAssetPath: MODEL_URL, delegate },
          runningMode: 'IMAGE',
          numPoses: 3,
          minPoseDetectionConfidence: 0.3,
          minPosePresenceConfidence: 0.3,
        })
      try {
        return await make('GPU')
      } catch (err) {
        console.warn('姿态识别 GPU 初始化失败，改用 CPU', err)
        return await make('CPU')
      }
    })().catch((err) => {
      // 失败不缓存，下次重试还能重新加载
      landmarkerPromise = null
      throw err
    })
  }
  return landmarkerPromise
}

export interface DetectedPose {
  /** 图像坐标（归一化到送去识别的那块画面：框选时是框选区域） */
  lm: PoseLandmark[]
  /** 以髋中为原点的三维坐标（米），已换算回未旋转画面的相机口径 */
  world: PoseLandmark[]
  meanVis: number
}

export interface DetectOutcome {
  /** 按把握度从高到低 */
  poses: DetectedPose[]
  /** 自动转正采用的角度（度，顺时针；0 = 没转） */
  rotationDeg: number
}

const meanVisibility = (pts: MpLandmark[]) =>
  KEY_INDICES.reduce((s, i) => s + Math.min(1, Math.max(0, pts[i]?.visibility ?? 0)), 0) / KEY_INDICES.length

/** 把画布顺时针转 deg 度到新画布（绕中心，画布尺寸按外接矩形放大，不裁内容）；弹窗的左转 / 右转按钮也用它 */
export function rotateCanvas(src: HTMLCanvasElement, deg: number): HTMLCanvasElement {
  const r = (deg * Math.PI) / 180
  const w = src.width
  const h = src.height
  const W = Math.ceil(Math.abs(w * Math.cos(r)) + Math.abs(h * Math.sin(r)))
  const H = Math.ceil(Math.abs(w * Math.sin(r)) + Math.abs(h * Math.cos(r)))
  const c = document.createElement('canvas')
  c.width = W
  c.height = H
  const ctx = c.getContext('2d')
  if (!ctx) return c
  ctx.translate(W / 2, H / 2)
  ctx.rotate(r)
  ctx.drawImage(src, -w / 2, -h / 2)
  return c
}

/** 角度评分：第一名的平均可见度 + 其他人的可信加分。只看第一名会被「单人分最高但漏掉别人」的角度带偏
 *  （比赛照片实测：90° 只认出一人 0.953，-45° 两人都认全 0.928 / 0.912） */
const rotationScore = (poses: DetectedPose[]) =>
  poses.reduce((s, p, i) => s + (i === 0 ? p.meanVis : Math.max(0, p.meanVis - EXTRA_CREDIT_BASE)), 0)

/** 两个人物「抢同一条肢体」：照片里两人重叠时，被挡住的那条腿/手会被模型安到旁边人身上，
 *  可见度还照样很高（比赛照片实测：红盔的右腿落在蓝盔的支撑腿上，可见度 1.00）。
 *  两套关键点的同一处腕 / 踝挨得很近时，两边这条肢体的末端和中段都按「拿不准」处理——
 *  宁可套用后多调两下，也不把别人的腿套上去。图像坐标按像素算距离（归一化坐标横竖比例不同） */
function flagSharedLimbs(poses: DetectedPose[], w: number, h: number) {
  if (poses.length < 2) return
  const px = (p: PoseLandmark) => [p.x * w, p.y * h]
  const dist = (a: PoseLandmark, b: PoseLandmark) => {
    const [ax, ay] = px(a)
    const [bx, by] = px(b)
    return Math.hypot(ax - bx, ay - by)
  }
  const torsoLen = (lm: PoseLandmark[]) => {
    const [sx, sy] = px(lm[11])
    const [tx, ty] = px(lm[12])
    const [hx, hy] = px(lm[23])
    const [ix, iy] = px(lm[24])
    return Math.hypot((sx + tx - hx - ix) / 2, (sy + ty - hy - iy) / 2)
  }
  const markLow = (pose: DetectedPose, i: number) => {
    const low = { visibility: 0 }
    pose.lm[i] = { ...pose.lm[i], ...low }
    if (pose.world[i]) pose.world[i] = { ...pose.world[i], ...low }
  }
  for (const [end, middle] of LIMB_CHAINS) {
    for (let i = 0; i < poses.length; i++) {
      for (let j = i + 1; j < poses.length; j++) {
        const a = poses[i].lm[end]
        const b = poses[j].lm[end]
        if (!a || !b) continue
        const reach = Math.min(torsoLen(poses[i].lm), torsoLen(poses[j].lm)) * SHARED_LIMB_RATIO
        if (dist(a, b) > reach) continue
        for (const pose of [poses[i], poses[j]]) {
          markLow(pose, end)
          markLow(pose, middle)
        }
      }
    }
  }
}

/** 识别一张画面：多个角度各试一次，取角度评分最高的那次的全部人；
 *  坐标换算回传入画布的口径（图像坐标按几何逆旋转，三维坐标绕视线轴逆旋转），预览直接画在原画上。
 *  每个角度几十毫秒（显卡），五个角度全试不提前收工——提前收工会错过把两个人都认全的角度 */
export async function detectPhoto(source: HTMLCanvasElement): Promise<DetectOutcome> {
  const landmarker = await loadPoseLandmarker()
  let best: { deg: number; poses: DetectedPose[]; score: number } | null = null
  for (const deg of ROTATIONS) {
    const canvas = deg === 0 ? source : rotateCanvas(source, deg)
    const res = landmarker.detect(canvas)
    const r = (deg * Math.PI) / 180
    const cos = Math.cos(r)
    const sin = Math.sin(r)
    const poses: DetectedPose[] = []
    res.landmarks.forEach((pts, i) => {
      const wp = res.worldLandmarks[i] ?? []
      const score = meanVisibility(pts)
      if (score <= 0) return
      poses.push({
        lm: pts.map((p) => {
          if (deg === 0) return { x: p.x, y: p.y, z: p.z, visibility: p.visibility }
          const dx = (p.x - 0.5) * canvas.width
          const dy = (p.y - 0.5) * canvas.height
          return {
            x: (cos * dx + sin * dy + source.width / 2) / source.width,
            y: (-sin * dx + cos * dy + source.height / 2) / source.height,
            z: p.z,
            visibility: p.visibility,
          }
        }),
        world: wp.map((p) => ({ x: cos * p.x + sin * p.y, y: -sin * p.x + cos * p.y, z: p.z, visibility: p.visibility })),
        meanVis: score,
      })
    })
    poses.sort((a, b) => b.meanVis - a.meanVis)
    const score = rotationScore(poses)
    if (!best || score > best.score) best = { deg, poses, score }
  }
  const poses = best?.poses ?? []
  flagSharedLimbs(poses, source.width, source.height)
  return { poses, rotationDeg: best?.deg ?? 0 }
}
