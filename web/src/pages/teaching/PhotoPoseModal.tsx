/** 教学演示「照片生成姿势」弹窗（v2.8.0，PRD 4.18 规则 12）：选照片 / 粘贴截图 → 自动转正 + 可框选人物 →
 *  本机识别 → 照片上叠画骨架（拿不准的关节标黄）→ 套用到选中人物。照片只在浏览器内存里处理，不上传。
 *  识别与坐标换算在 ./pose/detect.ts，套用后的骨骼拟合在 rig.ts applyPhotoPose */
import { useCallback, useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react'
import { Alert, Button, Checkbox, Modal, Segmented, Space, Spin, Typography } from 'antd'
import { detectPhoto, loadPoseLandmarker, rotateCanvas, VIS_THRESHOLD, type DetectOutcome } from './pose/detect'
import type { PoseLandmark } from './rig'

export interface PhotoApplyInput {
  world: PoseLandmark[]
  mirror: boolean
}

interface Props {
  open: boolean
  figLabel: string
  onClose: () => void
  onApply: (input: PhotoApplyInput) => void
}

/** 归一化矩形（相对工作画布） */
interface Rect {
  x: number
  y: number
  w: number
  h: number
}

/** 预览画布最大尺寸 */
const VIEW_MAX = { w: 560, h: 400 }
/** 送进模型前把长边限制到该像素（够识别，省内存） */
const WORK_MAX_SIDE = 1280
/** 骨架连线（MediaPipe 下标）与颜色：躯干白、人物左侧绿、右侧橙 */
const BONES: [number, number, string][] = [
  [11, 12, '#ffffff'], [11, 23, '#ffffff'], [12, 24, '#ffffff'], [23, 24, '#ffffff'],
  [11, 13, '#38e07a'], [13, 15, '#38e07a'], [15, 19, '#38e07a'],
  [12, 14, '#ff9f2e'], [14, 16, '#ff9f2e'], [16, 20, '#ff9f2e'],
  [23, 25, '#38e07a'], [25, 27, '#38e07a'], [27, 31, '#38e07a'],
  [24, 26, '#ff9f2e'], [26, 28, '#ff9f2e'], [28, 32, '#ff9f2e'],
]
/** 拿不准的颜色（任一端拿不准整段画黄）与要点点的关节 */
const LOW = '#ffd60a'
const KEY_JOINTS = [11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28]

/** 解码图片：createImageBitmap 按 EXIF 方向解（手机竖拍照片才不会躺倒），不支持的浏览器退回 <img> */
async function decodeImage(file: Blob): Promise<ImageBitmap | HTMLImageElement> {
  try {
    return await createImageBitmap(file, { imageOrientation: 'from-image' })
  } catch {
    const url = URL.createObjectURL(file)
    const img = new Image()
    img.src = url
    try {
      await img.decode()
    } catch (e) {
      URL.revokeObjectURL(url)
      throw e
    }
    // img 还要拿去画，晚点再释放
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
    return img
  }
}

function cropCanvas(src: HTMLCanvasElement, r: Rect): HTMLCanvasElement {
  const x = Math.round(r.x * src.width)
  const y = Math.round(r.y * src.height)
  const w = Math.max(1, Math.round(r.w * src.width))
  const h = Math.max(1, Math.round(r.h * src.height))
  const c = document.createElement('canvas')
  c.width = w
  c.height = h
  c.getContext('2d')?.drawImage(src, x, y, w, h, 0, 0, w, h)
  return c
}

const normRect = (a: { x: number; y: number }, b: { x: number; y: number }): Rect => ({
  x: Math.min(a.x, b.x),
  y: Math.min(a.y, b.y),
  w: Math.abs(a.x - b.x),
  h: Math.abs(a.y - b.y),
})

export default function PhotoPoseModal({ open, figLabel, onClose, onApply }: Props) {
  /** 工作画布（已按 EXIF 转正、长边 ≤ 1280） */
  const [src, setSrc] = useState<HTMLCanvasElement | null>(null)
  const [crop, setCrop] = useState<Rect | null>(null)
  const [cropping, setCropping] = useState(false)
  const [dragRect, setDragRect] = useState<Rect | null>(null)
  const [modelState, setModelState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [detecting, setDetecting] = useState(false)
  const [outcome, setOutcome] = useState<(DetectOutcome & { crop: Rect | null }) | null>(null)
  const [pick, setPick] = useState(0)
  const [mirror, setMirror] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const viewRef = useRef<HTMLCanvasElement>(null)
  const fileRef = useRef<HTMLInputElement>(null)
  /** 识别请求序号：只认最新一次的结果（连点重新识别 / 换图时旧结果作废） */
  const seqRef = useRef(0)
  const dragStartRef = useRef<{ x: number; y: number } | null>(null)

  const runDetect = useCallback(async (source: HTMLCanvasElement, rect: Rect | null) => {
    const seq = ++seqRef.current
    setDetecting(true)
    setError(null)
    try {
      const out = await detectPhoto(rect ? cropCanvas(source, rect) : source)
      if (seq !== seqRef.current) return
      setOutcome({ ...out, crop: rect })
      setPick(0)
    } catch (e) {
      if (seq !== seqRef.current) return
      setError(`识别失败：${e instanceof Error ? e.message : '未知错误'}。请检查网络后点「重新识别」`)
    } finally {
      if (seq === seqRef.current) setDetecting(false)
    }
  }, [])

  const loadFile = useCallback(
    async (file: File) => {
      if (!file.type.startsWith('image/')) {
        setError('请选择图片文件（JPG / PNG / WebP）')
        return
      }
      setError(null)
      try {
        const img = await decodeImage(file)
        const scale = Math.min(1, WORK_MAX_SIDE / Math.max(img.width, img.height))
        const c = document.createElement('canvas')
        c.width = Math.max(1, Math.round(img.width * scale))
        c.height = Math.max(1, Math.round(img.height * scale))
        c.getContext('2d')?.drawImage(img, 0, 0, c.width, c.height)
        if ('close' in img) img.close()
        setSrc(c)
        setCrop(null)
        setCropping(false)
        setOutcome(null)
        await runDetect(c, null)
      } catch {
        setError('图片读取失败，请换一张试试')
      }
    },
    [runDetect],
  )

  // 关闭时清空（照片与识别结果不留在内存里）
  useEffect(() => {
    if (open) return
    seqRef.current++
    setSrc(null)
    setCrop(null)
    setCropping(false)
    setDragRect(null)
    setOutcome(null)
    setError(null)
    setMirror(false)
    setPick(0)
    setDetecting(false)
  }, [open])

  // 打开即预加载模型（首次约 23MB），选完照片不用再等
  useEffect(() => {
    if (!open) return
    let alive = true
    setModelState('loading')
    loadPoseLandmarker()
      .then(() => {
        if (alive) setModelState('ready')
      })
      .catch(() => {
        if (alive) setModelState('error')
      })
    return () => {
      alive = false
    }
  }, [open])

  // Ctrl+V 粘贴截图
  useEffect(() => {
    if (!open) return
    const onPaste = (e: ClipboardEvent) => {
      const item = Array.from(e.clipboardData?.items ?? []).find((i) => i.type.startsWith('image/'))
      const f = item?.getAsFile()
      if (f) {
        e.preventDefault()
        void loadFile(f)
      }
    }
    window.addEventListener('paste', onPaste)
    return () => window.removeEventListener('paste', onPaste)
  }, [open, loadFile])

  // 画面：照片 + 框选框 + 骨架叠画
  useEffect(() => {
    const view = viewRef.current
    if (!view || !src) return
    const s = Math.min(VIEW_MAX.w / src.width, VIEW_MAX.h / src.height, 1)
    const W = Math.max(1, Math.round(src.width * s))
    const H = Math.max(1, Math.round(src.height * s))
    if (view.width !== W || view.height !== H) {
      view.width = W
      view.height = H
    }
    const ctx = view.getContext('2d')
    if (!ctx) return
    ctx.clearRect(0, 0, W, H)
    ctx.drawImage(src, 0, 0, W, H)
    const rect = dragRect ?? crop
    if (rect) {
      ctx.strokeStyle = '#38bdf8'
      ctx.lineWidth = 2
      ctx.setLineDash([6, 4])
      ctx.strokeRect(rect.x * W, rect.y * H, rect.w * W, rect.h * H)
      ctx.setLineDash([])
    }
    const pose = outcome?.poses[pick]
    if (!pose || !outcome) return
    // 关键点归一化到送去识别的那块画面（框选时是框内），先换回整张再乘显示尺寸
    const base = outcome.crop
    const bx = base?.x ?? 0
    const by = base?.y ?? 0
    const bw = base?.w ?? 1
    const bh = base?.h ?? 1
    const px = (p: PoseLandmark) => ({ x: (bx + p.x * bw) * W, y: (by + p.y * bh) * H })
    const low = (i: number) => (pose.lm[i]?.visibility ?? 0) < VIS_THRESHOLD
    const lw = Math.max(2, W / 220)
    ctx.lineWidth = lw
    ctx.lineCap = 'round'
    for (const [a, b, color] of BONES) {
      if (!pose.lm[a] || !pose.lm[b]) continue
      const isLow = low(a) || low(b)
      ctx.strokeStyle = isLow ? LOW : color
      ctx.globalAlpha = isLow ? 0.95 : 1
      const pa = px(pose.lm[a])
      const pb = px(pose.lm[b])
      ctx.beginPath()
      ctx.moveTo(pa.x, pa.y)
      ctx.lineTo(pb.x, pb.y)
      ctx.stroke()
    }
    ctx.globalAlpha = 1
    for (const i of KEY_JOINTS) {
      const p = pose.lm[i]
      if (!p) continue
      const q = px(p)
      ctx.beginPath()
      ctx.arc(q.x, q.y, lw * 1.4, 0, Math.PI * 2)
      ctx.fillStyle = low(i) ? LOW : '#111111'
      ctx.fill()
    }
  }, [src, outcome, pick, crop, dragRect])

  const toNorm = (ev: ReactPointerEvent<HTMLCanvasElement>) => {
    const r = ev.currentTarget.getBoundingClientRect()
    return {
      x: Math.min(1, Math.max(0, (ev.clientX - r.left) / r.width)),
      y: Math.min(1, Math.max(0, (ev.clientY - r.top) / r.height)),
    }
  }
  const onPointerDown = (ev: ReactPointerEvent<HTMLCanvasElement>) => {
    if (!cropping || !src) return
    // 手指已抬起等指针不活跃时 capture 会抛错，不影响框选（后面的 move/up 仍能收到）
    try {
      ev.currentTarget.setPointerCapture(ev.pointerId)
    } catch {
      // 忽略
    }
    dragStartRef.current = toNorm(ev)
    setDragRect({ ...dragStartRef.current, w: 0, h: 0 })
  }
  const onPointerMove = (ev: ReactPointerEvent<HTMLCanvasElement>) => {
    const s = dragStartRef.current
    if (!s) return
    setDragRect(normRect(s, toNorm(ev)))
  }
  const onPointerUp = (ev: ReactPointerEvent<HTMLCanvasElement>) => {
    const s = dragStartRef.current
    dragStartRef.current = null
    setDragRect(null)
    if (!s || !src) return
    const r = normRect(s, toNorm(ev))
    if (r.w * r.h < 0.01) return
    setCrop(r)
    setCropping(false)
    void runDetect(src, r)
  }

  const rotate = (deg: number) => {
    if (!src) return
    const c = rotateCanvas(src, deg)
    setSrc(c)
    setCrop(null)
    void runDetect(c, null)
  }

  const poses = outcome?.poses ?? []
  const pose = poses[Math.min(pick, Math.max(0, poses.length - 1))]
  const status = modelState !== 'ready' && !detecting ? '正在加载识别模型（首次使用约 23MB，之后走浏览器缓存）…' : null

  return (
    <Modal
      open={open}
      title={`照片生成姿势 → ${figLabel}`}
      width={640}
      onCancel={onClose}
      okText={`套用到${figLabel}`}
      okButtonProps={{ disabled: !pose, loading: detecting }}
      onOk={() => pose && onApply({ world: pose.world, mirror })}
      cancelText="取消"
    >
      <input
        ref={fileRef}
        type="file"
        accept="image/*"
        hidden
        onChange={(e) => {
          const f = e.target.files?.[0]
          if (f) void loadFile(f)
          e.target.value = ''
        }}
      />
      <Space wrap className="teaching-photo-toolbar">
        <Button size="small" onClick={() => fileRef.current?.click()}>选择照片</Button>
        <Typography.Text type="secondary">也可以直接 Ctrl+V 粘贴截图，或把图片拖到下面的区域</Typography.Text>
      </Space>
      <div
        className="teaching-photo-stage"
        onDragOver={(e) => e.preventDefault()}
        onDrop={(e) => {
          e.preventDefault()
          const f = e.dataTransfer.files?.[0]
          if (f) void loadFile(f)
        }}
      >
        {!src && <div className="teaching-photo-empty">选一张动作照片：单人、全身入镜、拍清楚，识别最准</div>}
        <canvas
          ref={viewRef}
          className={cropping ? 'is-cropping' : undefined}
          style={{ display: src ? 'block' : 'none' }}
          onPointerDown={onPointerDown}
          onPointerMove={onPointerMove}
          onPointerUp={onPointerUp}
          onPointerCancel={() => {
            dragStartRef.current = null
            setDragRect(null)
          }}
        />
        {(status || detecting) && (
          <div className="teaching-photo-busy">
            <Spin size="small" />
            <span>{status ?? '识别中…（首次会多等几秒准备显卡）'}</span>
          </div>
        )}
      </div>
      {src && (
        <Space wrap className="teaching-photo-toolbar">
          <Button size="small" onClick={() => rotate(-90)}>左转 90°</Button>
          <Button size="small" onClick={() => rotate(90)}>右转 90°</Button>
          <Button size="small" type={cropping ? 'primary' : 'default'} onClick={() => { setCropping((v) => !v); setDragRect(null) }}>
            框选人物
          </Button>
          {crop && (
            <Button size="small" onClick={() => { setCrop(null); void runDetect(src, null) }}>清除框选</Button>
          )}
          <Button size="small" onClick={() => void runDetect(src, crop)} disabled={detecting}>重新识别</Button>
        </Space>
      )}
      {error && <Alert type="error" showIcon message={error} style={{ marginTop: 8 }} />}
      {modelState === 'error' && !error && (
        <Alert type="warning" showIcon message="识别模型加载失败" description="请检查网络后点「重新识别」重试。" style={{ marginTop: 8 }} />
      )}
      {outcome && !detecting && !error && (
        poses.length === 0 ? (
          <Alert type="warning" showIcon message="没认出人" description="试试左转 / 右转 90°，或点「框选人物」把人框起来再识别。" style={{ marginTop: 8 }} />
        ) : (
          <>
            {poses.length > 1 && (
              <div className="teaching-row" style={{ marginTop: 8 }}>
                <span className="teaching-label">识别到 {poses.length} 人</span>
                <Segmented
                  size="small"
                  value={pick}
                  onChange={(v) => setPick(v as number)}
                  options={poses.map((_, i) => ({ label: `人物 ${i + 1}`, value: i }))}
                />
                <Typography.Text type="secondary">要指定某人可先「框选人物」</Typography.Text>
              </div>
            )}
            <Typography.Paragraph type="secondary" className="teaching-hint" style={{ marginTop: 6, marginBottom: 0 }}>
              {outcome.rotationDeg !== 0 && `已自动转正（${outcome.rotationDeg > 0 ? '顺时针' : '逆时针'} ${Math.abs(outcome.rotationDeg)}°）后再识别。`}
              绿 = 人物左侧、橙 = 右侧、白 = 躯干；<span style={{ color: LOW, fontWeight: 600 }}>黄色 = 拿不准</span>
              ，套用后这些关节保持原姿势并在场景里标黄，需要手动调。
              <Checkbox checked={mirror} onChange={(e) => setMirror(e.target.checked)} style={{ marginLeft: 8 }}>
                左右互换（模型偶尔认反左右）
              </Checkbox>
            </Typography.Paragraph>
          </>
        )
      )}
    </Modal>
  )
}
