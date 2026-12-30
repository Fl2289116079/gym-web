/** 教学演示（FR-20，PRD 4.18）：3D 动作模拟与教学分析（v2.5.0 按《火柴人计划》升级）。
 *  左侧 Tabs 控制面板（动作/攻防/显示/模板）+ 右侧 three.js 场景 + 底部关键帧时间轴：
 *  拖关节摆姿势（可数值微调）、关键帧轨道播放（逐帧/倍速/循环/拖转）、
 *  双人攻防（拖身体移站位、朝向、起始延迟、同步播放）、攻击目标/轨迹/接触判定、
 *  文字标注、撤销恢复、模板与项目（localStorage + JSON 导入导出）、WebM 录制。
 *  render-on-demand：静止不渲染，只有交互/播放/录制才画帧（PRD 4.18 省资源规则）。
 *  本页 React.lazy 懒加载，three.js 只进本页异步 chunk（App.tsx） */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  Alert, Button, Card, Checkbox, ColorPicker, Divider, Input, InputNumber, List, message,
  Segmented, Select, Slider, Space, Spin, Switch, Tabs, Tag, Tooltip, Typography,
} from 'antd'
import {
  DownloadOutlined, FullscreenOutlined, FullscreenExitOutlined, LeftOutlined, PauseCircleOutlined,
  PictureOutlined, LockOutlined, PlayCircleOutlined, RedoOutlined, RightOutlined, UndoOutlined, UnlockOutlined,
} from '@ant-design/icons'
import * as THREE from 'three'
import { TeachingEngine, webglAvailable, type EditView, type FigState } from './engine'
import { FIGURE_LABELS, POSE_PRESETS } from './poses'
import { ATTACK_LIMBS, TARGET_DEFS } from './targets'
import { DEFAULT_SEG_MS, frameTimesMs, projectDurationMs, type FigTrack } from './timeline'
import { JOINT_DEFS, type Pose, type PoseLandmark } from './rig'
import PhotoPoseModal from './PhotoPoseModal'
import {
  deleteProject, deserializePose, exportJson, importJsonFile, listProjects, saveProject,
  serializePose, type StoredProject, type TeachingProject,
} from './templates'
import './teaching.css'

/** 撤销快照：姿势 + 站位/朝向/延迟 + 轨道全量（小数据，最多 50 步） */
interface Snapshot {
  figCount: number
  poses: Pose[]
  states: FigState[]
  tracks: FigTrack[]
}

const FRESH_STATE: FigState = { posX: 0, posZ: 0, facingDeg: 0, delayMs: 0 }
const FRESH_TRACK: FigTrack = { segMs: DEFAULT_SEG_MS, frames: [] }

const fmtTime = (ms: number) => `${(ms / 1000).toFixed(1)}s`

export default function TeachingDemo() {
  const hostRef = useRef<HTMLDivElement>(null)
  const sceneRef = useRef<HTMLDivElement>(null)
  const engineRef = useRef<TeachingEngine | null>(null)
  const [webglOk] = useState(webglAvailable)
  const [ready, setReady] = useState(false)
  const [loadError, setLoadError] = useState<string | null>(null)

  const [figCount, setFigCount] = useState(1)
  const [selectedFig, setSelectedFig] = useState(0)
  const [selectedJoint, setSelectedJoint] = useState<string | null>(null)
  const [states, setStates] = useState<FigState[]>([{ ...FRESH_STATE }])
  const [tracks, setTracks] = useState<FigTrack[]>([{ ...FRESH_TRACK }])
  const [selFrame, setSelFrame] = useState<number | null>(null)

  const [showLines, setShowLines] = useState(true)
  const [showJoints, setShowJoints] = useState(true)
  const [stickMode, setStickMode] = useState(false)
  /** 躯干立体盒（v2.7.0）：只在火柴人模式生效 */
  const [torsoBox, setTorsoBox] = useState(true)
  const [accentHex, setAccentHex] = useState('#38BDF8')
  const [jointScale, setJointScale] = useState(1)
  const [angleLabels, setAngleLabels] = useState(false)
  const [fullscreen, setFullscreen] = useState(false)
  /** 摆姿势视角：2D 四档锁定正视图（拖动只改画面两轴），3D 自由观看播放 */
  const [editView, setEditView] = useState<EditView>('free')
  /** 视角锁止（v2.6.1）：自由档下冻住当前机位，空格键/按钮切换 */
  const [viewLocked, setViewLocked] = useState(false)

  const [playing, setPlayingState] = useState(false)
  const [tMs, setTMs] = useState(0)
  const [speed, setSpeed] = useState(1)
  const [loopOn, setLoopOn] = useState(true)
  const [recording, setRecording] = useState(false)
  const [gestureVersion, setGestureVersion] = useState(0)
  const [histVersion, setHistVersion] = useState(0)

  const [limb, setLimb] = useState(ATTACK_LIMBS[0].key)
  const [targetFig, setTargetFig] = useState<number | null>(null)
  const [targetKeys, setTargetKeys] = useState<string[]>([])
  const [showTrail, setShowTrail] = useState(false)
  const [hud, setHud] = useState<{ distance: string | null; contact: string | null }>({ distance: null, contact: null })

  const [annText, setAnnText] = useState('')
  const [placing, setPlacing] = useState(false)
  const [anns, setAnns] = useState<{ id: number; text: string }[]>([])
  const [jointDelta, setJointDeltaState] = useState<[number, number, number] | null>(null)

  const [projects, setProjects] = useState<StoredProject[]>(() => listProjects())
  const [projName, setProjName] = useState('')
  /** 「照片生成姿势」弹窗（v2.8.0） */
  const [photoOpen, setPhotoOpen] = useState(false)

  // PRD 4.18 规则 10：系统开启「减弱动态效果」时播放直接切到末帧
  const prefersReduced = useMemo(
    () => typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches,
    [],
  )

  // 最新面板值 ref：引擎回调与撤销快照都要读当下值，不进依赖数组
  const tracksRef = useRef(tracks)
  tracksRef.current = tracks
  const statesRef = useRef(states)
  statesRef.current = states
  const figCountRef = useRef(figCount)
  figCountRef.current = figCount
  const jointScaleRef = useRef(jointScale)
  jointScaleRef.current = jointScale
  const pendingAnnRef = useRef('')
  const recorderRef = useRef<MediaRecorder | null>(null)

  const duration = useMemo(() => projectDurationMs(tracks, states.map((s) => s?.delayMs ?? 0)), [tracks, states])

  // ── 撤销/恢复 ───────────────────────────────────────────────
  const undoStack = useRef<Snapshot[]>([])
  const redoStack = useRef<Snapshot[]>([])

  const snapshotNow = useCallback((): Snapshot => {
    const e = engineRef.current
    return {
      figCount: figCountRef.current,
      poses: e?.snapshotPoses() ?? [],
      states: statesRef.current.map((s) => ({ ...s })),
      tracks: tracksRef.current.map((t) => ({ segMs: t.segMs, frames: t.frames.map((f) => ({ ...f })) })),
    }
  }, [])

  const pushUndo = useCallback(() => {
    undoStack.current.push(snapshotNow())
    if (undoStack.current.length > 50) undoStack.current.shift()
    redoStack.current = []
    setHistVersion((v) => v + 1)
  }, [snapshotNow])

  const restore = useCallback((snap: Snapshot) => {
    const e = engineRef.current
    if (!e) return
    e.pause()
    setPlayingState(false)
    setFigCount(snap.figCount)
    setSelectedFig((cur) => Math.min(cur, snap.figCount - 1))
    setStates(snap.states.map((s) => ({ ...s })))
    setTracks(snap.tracks.map((t) => ({ segMs: t.segMs, frames: t.frames.map((f) => ({ ...f })) })))
    setSelFrame(null)
    e.applyPoses(snap.poses)
    setHistVersion((v) => v + 1)
  }, [])

  const undo = useCallback(() => {
    const snap = undoStack.current.pop()
    if (!snap) return
    redoStack.current.push(snapshotNow())
    restore(snap)
  }, [restore, snapshotNow])

  const redo = useCallback(() => {
    const snap = redoStack.current.pop()
    if (!snap) return
    undoStack.current.push(snapshotNow())
    restore(snap)
  }, [restore, snapshotNow])

  // histVersion 仅用于在撤销栈变化时触发重渲染；深度在渲染期现算
  const undoDepth = histVersion >= 0 ? undoStack.current.length : 0
  const redoDepth = histVersion >= 0 ? redoStack.current.length : 0

  // 视角锁止（v2.6.1）：空格键随时切换（输入框打字时忽略）；2D 档本身已锁定不用切
  const viewLockedRef = useRef(viewLocked)
  viewLockedRef.current = viewLocked
  const toggleLock = useCallback(() => {
    if (editView !== 'free') return
    const next = !viewLockedRef.current
    setViewLocked(next)
    engineRef.current?.setViewLocked(next)
  }, [editView])
  useEffect(() => {
    const onKey = (ev: KeyboardEvent) => {
      if (ev.code !== 'Space') return
      const tag = (ev.target as HTMLElement | null)?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA') return
      ev.preventDefault()
      toggleLock()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [toggleLock])

  // 场景内状态提示：2D 档显示方向口诀（哪边是人物前方），自由档锁止时提示解锁方式
  const viewHud =
    editView === 'front'
      ? '2D 正面 · 在此调左右和上下，前后深度切左/右侧面'
      : editView === 'left'
        ? '2D 左侧面 · 屏幕左侧=人物前方（调前后和上下）'
        : editView === 'right'
          ? '2D 右侧面 · 屏幕右侧=人物前方（调前后和上下）'
          : editView === 'top'
            ? '2D 俯视 · 屏幕下方=人物前方（调左右、前后；拖胸部把手=拧躯干）'
            : viewLocked
              ? '视角已锁止 · 拖动只改画面两轴方向，按空格解锁'
              : null

  // 快捷键：Ctrl/Cmd+Z 撤销、+Shift 恢复（输入框打字时忽略）
  useEffect(() => {
    const onKey = (ev: KeyboardEvent) => {
      if (!(ev.ctrlKey || ev.metaKey) || ev.key.toLowerCase() !== 'z') return
      const tag = (ev.target as HTMLElement | null)?.tagName
      if (tag === 'INPUT' || tag === 'TEXTAREA') return
      ev.preventDefault()
      if (ev.shiftKey) redo()
      else undo()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [undo, redo])

  // ── 场景生命周期（一次性建立） ───────────────────────────────
  useEffect(() => {
    if (!webglOk || !hostRef.current) return
    const engine = TeachingEngine.create(hostRef.current, {
      onFigSelected: (i) => {
        setSelectedFig(i)
        setSelFrame(null)
      },
      onJointSelected: (name) => setSelectedJoint(name),
      onPoseGestureStart: () => pushUndo(),
      onFigMoved: (i, x, z) => {
        setStates((prev) => prev.map((s, idx) => (idx === i ? { ...s, posX: x, posZ: z } : s)))
      },
      onGestureEnd: () => setGestureVersion((v) => v + 1),
      onPlayTick: (t) => setTMs(t),
      onPlayEnd: () => {
        setPlayingState(false)
        // 录制模式：一轮播完自动收尾下载
        const rec = recorderRef.current
        if (rec && rec.state === 'recording') rec.stop()
      },
      onHud: (h) => setHud(h),
    }, jointScaleRef)
    engineRef.current = engine
    engine.onPlacePoint = (pos) => {
      const a = engine.annotations.add(pendingAnnRef.current, pos)
      setAnns((prev) => [...prev, { id: a.id, text: a.text }])
      setPlacing(false)
      message.success(`已添加标注「${pendingAnnRef.current}」，点场景可继续添加`)
    }
    engine
      .init()
      .then(() => {
        if (engineRef.current === engine) {
          setReady(true)
          if (import.meta.env.DEV) {
            ;(window as unknown as Record<string, unknown>).__teachingEngine = engine
          }
        }
      })
      .catch((err) => {
        console.error('教学演示模型加载失败', err)
        setLoadError('人模模型加载失败，请检查网络后刷新重试')
      })
    return () => {
      engine.dispose()
      engineRef.current = null
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [webglOk])

  // 人模增减：新增的给默认站位与空轨道
  useEffect(() => {
    const e = engineRef.current
    if (!e || !ready || !e.template) return
    e.ensureFigCount(figCount)
    setStates((prev) => {
      const next = [...prev]
      for (let i = prev.length; i < figCount; i++) {
        next.push({ ...FRESH_STATE, posX: (i - (figCount - 1) / 2) * 1.0 })
      }
      return next.slice(0, figCount)
    })
    setTracks((prev) => {
      const next = [...prev]
      for (let i = prev.length; i < figCount; i++) next.push({ ...FRESH_TRACK })
      return next.slice(0, figCount)
    })
  }, [figCount, ready])

  // 面板 → 引擎：站位/轨道/显示/攻击/速度/循环
  useEffect(() => {
    if (ready) engineRef.current?.setStates(states)
  }, [states, ready])
  useEffect(() => {
    if (ready) engineRef.current?.setTracks(tracks)
  }, [tracks, ready])
  useEffect(() => {
    if (ready) {
      engineRef.current?.setVisual({ selectedFig, accentHex, showLines, showJoints, jointScale, stickMode, torsoBox, angleLabels })
    }
  }, [selectedFig, accentHex, showLines, showJoints, jointScale, stickMode, torsoBox, angleLabels, ready])
  useEffect(() => {
    if (ready) {
      engineRef.current?.setAttackConfig({ attackFigIndex: selectedFig, limb, targetFigIndex: targetFig, targets: targetKeys, showTrail })
    }
  }, [selectedFig, limb, targetFig, targetKeys, showTrail, ready])
  useEffect(() => {
    engineRef.current?.setSpeed(speed)
  }, [speed])
  useEffect(() => {
    engineRef.current?.setLoop(loopOn)
  }, [loopOn])
  // 摆姿势视角（2D 三档锁定 / 3D 自由）
  useEffect(() => {
    if (ready) engineRef.current?.setEditView(editView)
  }, [editView, ready])
  // 轨道编辑后项目总时长实时同步给引擎（播放到头判定用）
  useEffect(() => {
    if (engineRef.current) engineRef.current.durationMs = duration
  }, [duration])

  // 自测辅助（PRD 4.18 验收）：?pose=<key> 直接给人物一套预设动作
  const poseAppliedRef = useRef(false)
  useEffect(() => {
    const e = engineRef.current
    if (!e || !ready || poseAppliedRef.current) return
    poseAppliedRef.current = true
    const key = new URLSearchParams(window.location.search).get('pose')
    const preset = POSE_PRESETS.find((p) => p.key === key)
    if (preset && e.figs[0]) {
      e.figs[0].applyPose(e.figs[0].buildPose(preset.joints))
      e.notifyPoseEdited()
    }
  }, [ready])

  // ── 关键帧操作 ───────────────────────────────────────────────
  const curTrack = tracks[selectedFig]

  const addKeyframe = () => {
    const fig = engineRef.current?.figs[selectedFig]
    if (!fig) return
    pushUndo()
    const pose = fig.snapshot()
    setTracks((prev) =>
      prev.map((t, i) => (i === selectedFig ? { ...t, frames: [...t.frames, pose] } : t)),
    )
    setSelFrame(curTrack.frames.length)
    message.success(`已添加第 ${curTrack.frames.length + 1} 帧`)
  }

  const replaceKeyframe = () => {
    const fig = engineRef.current?.figs[selectedFig]
    if (!fig || selFrame == null || !curTrack.frames[selFrame]) return
    pushUndo()
    const pose = fig.snapshot()
    setTracks((prev) =>
      prev.map((t, i) =>
        i === selectedFig ? { ...t, frames: t.frames.map((f, fi) => (fi === selFrame ? pose : f)) } : t,
      ),
    )
    message.success(`已替换第 ${selFrame + 1} 帧为当前姿势`)
  }

  const deleteKeyframe = () => {
    if (selFrame == null || !curTrack.frames[selFrame]) return
    pushUndo()
    setTracks((prev) =>
      prev.map((t, i) => (i === selectedFig ? { ...t, frames: t.frames.filter((_, fi) => fi !== selFrame) } : t)),
    )
    setSelFrame(null)
  }

  const clearTrack = () => {
    if (!curTrack.frames.length) return
    pushUndo()
    setTracks((prev) => prev.map((t, i) => (i === selectedFig ? { ...t, frames: [] } : t)))
    setSelFrame(null)
  }

  /** 跳到选中人物的第 idx 帧（并摆出该帧姿势） */
  const gotoFrame = (idx: number) => {
    const st = states[selectedFig]
    const t = tracks[selectedFig]
    if (!st || !t) return
    const time = frameTimesMs(t, st.delayMs)[idx]
    if (time == null) return
    engineRef.current?.seek(time)
    setSelFrame(idx)
  }

  const stepFrame = (dir: 1 | -1) => {
    const st = states[selectedFig]
    const t = tracks[selectedFig]
    if (!st || !t || !t.frames.length) return
    const times = frameTimesMs(t, st.delayMs)
    const target =
      dir === 1
        ? times.find((x) => x > tMs + 1) ?? (tMs < duration ? duration : null)
        : [...times].reverse().find((x) => x < tMs - 1) ?? null
    if (target == null) return
    engineRef.current?.pause()
    engineRef.current?.seek(target)
    setPlayingState(false)
  }

  // ── 播放 ────────────────────────────────────────────────────
  const togglePlay = () => {
    const e = engineRef.current
    if (!e || !ready) return
    if (playing) {
      e.pause()
      setPlayingState(false)
      return
    }
    if (duration <= 0) {
      message.info('请先摆好姿势并「添加关键帧」（至少两帧才能看出动作过程）')
      return
    }
    if (prefersReduced) {
      e.jumpToEnd()
      setTMs(e.playT)
      return
    }
    if (tMs >= duration) e.playFromStart(duration)
    else e.resume()
    setPlayingState(true)
  }

  const scrub = (v: number) => {
    engineRef.current?.seek(v)
  }

  // ── 录制（MediaRecorder，浏览器原生零依赖） ───────────────────
  const recordingSupported =
    typeof MediaRecorder !== 'undefined' &&
    typeof HTMLCanvasElement !== 'undefined' &&
    'captureStream' in HTMLCanvasElement.prototype

  const startRecording = () => {
    const e = engineRef.current
    if (!e || !ready) return
    if (duration <= 0) {
      message.info('请先摆好姿势并「添加关键帧」（至少两帧）再录制')
      return
    }
    const canvas = e.renderer.domElement
    const stream = canvas.captureStream(30)
    const mime = ['video/webm;codecs=vp9', 'video/webm', 'video/mp4'].find((m) => MediaRecorder.isTypeSupported(m))
    if (!mime) {
      message.error('当前浏览器不支持视频录制，请用 Chrome / Edge / Safari 最新版')
      return
    }
    const rec = new MediaRecorder(stream, { mimeType: mime, videoBitsPerSecond: 8_000_000 })
    const chunks: Blob[] = []
    rec.ondataavailable = (ev) => {
      if (ev.data.size) chunks.push(ev.data)
    }
    rec.onstop = () => {
      const blob = new Blob(chunks, { type: mime })
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob)
      a.download = `教学演示-${new Date().toISOString().slice(0, 10)}.${mime.includes('mp4') ? 'mp4' : 'webm'}`
      a.click()
      setTimeout(() => URL.revokeObjectURL(a.href), 5000)
      setRecording(false)
      e.setForceRender(false)
      message.success('录制完成，视频已下载')
    }
    recorderRef.current = rec
    rec.start()
    setRecording(true)
    e.setForceRender(true)
    e.playFromStart(duration)
    setPlayingState(true)
  }

  // ── 预设/复制/数值 ───────────────────────────────────────────
  const applyPreset = (key: string) => {
    const e = engineRef.current
    const fig = e?.figs[selectedFig]
    const preset = POSE_PRESETS.find((p) => p.key === key)
    if (!fig || !preset || !e) return
    pushUndo()
    fig.applyPose(fig.buildPose(preset.joints))
    e.notifyPoseEdited()
  }

  const [copyTarget, setCopyTarget] = useState(1)
  const copyPose = () => {
    const e = engineRef.current
    if (!e || copyTarget === selectedFig || !e.figs[copyTarget]) return
    const src = e.figs[selectedFig]?.snapshot()
    if (!src) return
    pushUndo()
    e.figs[copyTarget].applyPose(src)
    e.notifyPoseEdited()
    message.success(`已把${FIGURE_LABELS[selectedFig]}的姿势复制给${FIGURE_LABELS[copyTarget]}`)
  }

  /** 照片生成姿势（v2.8.0）：识别结果交给引擎拟合；没认准的关节保持原姿势并标黄，提示教练手动调 */
  const applyPhoto = (input: { world: PoseLandmark[]; mirror: boolean }) => {
    const e = engineRef.current
    if (!e || !ready) return
    pushUndo()
    const out = e.applyPhotoPose(selectedFig, input.world, { mirror: input.mirror })
    if (out.facingDeg != null) {
      const facing = Math.round(out.facingDeg) % 360
      setStates((prev) => prev.map((s, i) => (i === selectedFig ? { ...s, facingDeg: facing } : s)))
    }
    setGestureVersion((g) => g + 1)
    setPhotoOpen(false)
    if (out.skipped.length) {
      const labels = out.skipped.map((n) => JOINT_DEFS.find((j) => j.name === n)?.label ?? n).join('、')
      message.warning(`已套用照片姿势；${out.skipped.length} 处没认准（${labels}）保持原姿势并已标黄，请手动调整`, 6)
    } else {
      message.success(`已套用照片姿势到${FIGURE_LABELS[selectedFig]}，可继续微调后「存当前姿势」`)
    }
  }

  /** 关节数值（世界系欧拉增量，与预设动作同口径）：点关节球带入，输入即改姿势。
   *  gestureVersion 在手势结束/数值修改后递增，触发这里重算显示 */
  useEffect(() => {
    const e = engineRef.current
    if (!e || !selectedJoint || !ready) {
      setJointDeltaState(null)
      return
    }
    setJointDeltaState(e.getJointDelta(selectedFig, selectedJoint))
  }, [gestureVersion, selectedJoint, selectedFig, ready])

  const onJointDeltaInput = (axis: 0 | 1 | 2, v: number | null) => {
    const e = engineRef.current
    if (!e || !selectedJoint || !jointDelta) return
    const next: [number, number, number] = [...jointDelta]
    next[axis] = v ?? 0
    e.setJointDelta(selectedFig, selectedJoint, next)
    setGestureVersion((g) => g + 1)
  }

  // ── 躯干扭转（v2.7.0）：肩线相对髋线绕躯干轴的夹角，正数 = 肩向人物右侧转（左肩向前） ──
  const torsoTwist = useMemo(
    () => Math.round(engineRef.current?.getTorsoTwist(selectedFig) ?? 0),
    // gestureVersion：拖拽 / 数值改动；histVersion：预设、模板、撤销恢复（都经 pushUndo）；tMs：播放与跳帧
    [gestureVersion, histVersion, selectedFig, tMs, ready],
  )
  const onTwistChange = (v: number | null) => {
    const e = engineRef.current
    if (!e || v == null) return
    e.setTorsoTwist(selectedFig, v)
    setGestureVersion((g) => g + 1)
  }

  // ── 站位/朝向 ───────────────────────────────────────────────
  const nudge = (dir: 'fwd' | 'back' | 'left' | 'right') => {
    setStates((prev) =>
      prev.map((s, i) => {
        if (i !== selectedFig) return s
        const th = (s.facingDeg * Math.PI) / 180
        const fwd = { x: Math.sin(th), z: Math.cos(th) } // facing 0° 面朝 +Z
        const right = { x: -fwd.z, z: fwd.x } // 人物右侧（左 = +X 口径）
        const step = 0.25
        const dx = (dir === 'fwd' ? fwd.x : dir === 'back' ? -fwd.x : dir === 'left' ? -right.x : right.x) * step
        const dz = (dir === 'fwd' ? fwd.z : dir === 'back' ? -fwd.z : dir === 'left' ? -right.z : right.z) * step
        return {
          ...s,
          posX: Math.max(-3.2, Math.min(3.2, s.posX + dx)),
          posZ: Math.max(-2.6, Math.min(3.6, s.posZ + dz)),
        }
      }),
    )
  }

  const rotateFacing = (d: number) => {
    setStates((prev) => prev.map((s, i) => (i === selectedFig ? { ...s, facingDeg: (s.facingDeg + d + 360) % 360 } : s)))
  }

  const setDelay = (sec: number | null) => {
    const v = Math.max(0, (sec ?? 0) * 1000)
    setStates((prev) => prev.map((s, i) => (i === selectedFig ? { ...s, delayMs: v } : s)))
  }

  /** 「显示」页的视角预设属于 3D 自由档：若正处在 2D 摆姿势档，一并切回自由档，面板与画面保持一致 */
  const applyView = (kind: 'front' | 'side' | 'back' | 'home') => {
    setEditView('free')
    setViewLocked(false)
    engineRef.current?.setView(kind)
  }

  // ── 标注 ────────────────────────────────────────────────────
  const startPlacing = () => {
    const text = annText.trim()
    if (!text) {
      message.info('请先在输入框写好标注文字，再点场景位置')
      return
    }
    pendingAnnRef.current = text
    engineRef.current?.setPlacing(true)
    setPlacing(true)
  }
  const cancelPlacing = () => {
    engineRef.current?.setPlacing(false)
    setPlacing(false)
  }
  const removeAnn = (id: number) => {
    engineRef.current?.annotations.remove(id)
    setAnns((prev) => prev.filter((a) => a.id !== id))
  }

  // ── 模板/项目 ───────────────────────────────────────────────
  const buildProject = (kind: 'pose' | 'scene'): TeachingProject => {
    const e = engineRef.current
    if (kind === 'pose') {
      const pose = e?.figs[selectedFig]?.snapshot()
      return {
        version: 1,
        kind: 'pose',
        figCount: 1,
        figs: [{ ...FRESH_STATE, segMs: DEFAULT_SEG_MS, frames: pose ? [serializePose(pose)] : [] }],
        annotations: [],
        attack: null,
      }
    }
    return {
      version: 1,
      kind: 'scene',
      figCount,
      figs: states.map((s, i) => ({
        posX: s.posX,
        posZ: s.posZ,
        facingDeg: s.facingDeg,
        delayMs: s.delayMs,
        segMs: tracks[i]?.segMs ?? DEFAULT_SEG_MS,
        frames: (tracks[i]?.frames ?? []).map(serializePose),
      })),
      annotations: e ? e.annotations.list().map((a) => ({ text: a.text, pos: [...a.pos] as [number, number, number] })) : [],
      attack: { limb, targetFig, targets: targetKeys, showTrail },
    }
  }

  const requireName = () => {
    const name = projName.trim()
    if (!name) {
      message.info('请先给模板起个名字')
      return null
    }
    return name
  }

  const savePoseTpl = () => {
    const name = requireName()
    if (!name) return
    setProjects(saveProject(name, buildProject('pose')))
    message.success('姿势模板已保存')
  }
  const saveSceneTpl = () => {
    const name = requireName()
    if (!name) return
    setProjects(saveProject(name, buildProject('scene')))
    message.success('完整场景已保存（含站位、动作轨道、标注与攻击设置）')
  }

  /** 还原一个模板/项目数据；name 仅用于提示文案 */
  const loadProjectData = (d: TeachingProject, name: string) => {
    const e = engineRef.current
    if (!e) return
    pushUndo()
    e.pause()
    setPlayingState(false)
    if (d.kind === 'pose') {
      const frame = d.figs[0]?.frames[0]
      if (!frame) {
        message.warning('该模板没有姿势数据')
        return
      }
      const fig = e.figs[selectedFig]
      if (fig) fig.applyPose(deserializePose(frame))
      e.notifyPoseEdited()
      message.success(`已把「${name}」套用到${FIGURE_LABELS[selectedFig]}`)
      return
    }
    e.annotations.clear()
    setAnns([])
    setFigCount(d.figCount)
    setStates(
      d.figs.map((f) =>
        f ? { posX: f.posX, posZ: f.posZ, facingDeg: f.facingDeg, delayMs: f.delayMs } : { ...FRESH_STATE },
      ),
    )
    setTracks(d.figs.map((f) => ({ segMs: f?.segMs ?? DEFAULT_SEG_MS, frames: (f?.frames ?? []).map(deserializePose) })))
    for (const a of d.annotations) e.annotations.add(a.text, new THREE.Vector3(...a.pos))
    setAnns(e.annotations.list().map((a) => ({ id: a.id, text: a.text })))
    if (d.attack) {
      setLimb(d.attack.limb)
      setTargetFig(d.attack.targetFig)
      setTargetKeys(d.attack.targets)
      setShowTrail(d.attack.showTrail)
    }
    setSelFrame(null)
    e.seek(0)
    message.success(`已载入场景「${name}」`)
  }

  const loadProject = (item: StoredProject) => loadProjectData(item.data, item.name)

  const onImportFile = async (file: File) => {
    try {
      const data = await importJsonFile(file)
      loadProjectData(data, file.name.replace(/\.json$/i, ''))
    } catch {
      message.error('文件格式不正确，请选择本页导出的 JSON')
    }
    return false
  }

  const deleteTpl = (id: string) => {
    setProjects(deleteProject(id))
    message.success('已删除')
  }

  // ── 视图/导出/重置 ───────────────────────────────────────────
  const toggleFullscreen = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => undefined)
    else sceneRef.current?.requestFullscreen().catch(() => undefined)
  }
  useEffect(() => {
    const sync = () => setFullscreen(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', sync)
    return () => document.removeEventListener('fullscreenchange', sync)
  }, [])
  const fullscreenSupported = typeof sceneRef.current?.requestFullscreen === 'function'

  const downloadShot = () => {
    const e = engineRef.current
    if (!e) return
    // 不开 preserveDrawingBuffer：取像素前当场补渲染一帧即可
    e.renderer.render(e.scene, e.camera)
    const url = e.renderer.domElement.toDataURL('image/png')
    const a = document.createElement('a')
    a.href = url
    a.download = `教学演示-${new Date().toISOString().slice(0, 10)}.png`
    a.click()
  }

  const resetAll = () => {
    const e = engineRef.current
    if (!e) return
    pushUndo()
    e.pause()
    setPlayingState(false)
    e.resetAllPoses()
    e.resetCamera()
    e.clearTrail()
    e.annotations.clear()
    setAnns([])
    setFigCount(1)
    setSelectedFig(0)
    setSelectedJoint(null)
    setSelFrame(null)
    setStates([{ ...FRESH_STATE }])
    setTracks([{ ...FRESH_TRACK }])
    setTMs(0)
    setTargetFig(null)
    setTargetKeys([])
    setEditView('free')
    setViewLocked(false)
  }

  if (!webglOk) {
    return (
      <Card className="teaching-page-fallback">
        <Alert type="warning" showIcon message="当前浏览器不支持 3D 显示" description="教学演示需要浏览器的 WebGL 能力，请更换现代浏览器（Chrome / Edge / Safari 最新版）后访问。" />
      </Card>
    )
  }

  const curState = states[selectedFig] ?? FRESH_STATE
  const jointLabel = selectedJoint ? JOINT_DEFS.find((j) => j.name === selectedJoint)?.label : null
  const tickTimes = curTrack.frames.length ? frameTimesMs(curTrack, curState.delayMs) : []

  // ── 面板内容 ────────────────────────────────────────────────
  const poseTab = (
    <>
      <div className="teaching-row">
        <span className="teaching-label">当前人物</span>
        <Segmented
          size="small"
          value={selectedFig}
          onChange={(v) => {
            setSelectedFig(v as number)
            setSelFrame(null)
          }}
          options={FIGURE_LABELS.slice(0, figCount).map((label, i) => ({ label, value: i }))}
        />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">人物数量</span>
        <Slider
          min={1}
          max={5}
          value={figCount}
          onChange={(v) => {
            setFigCount(v)
            if (selectedFig >= v) setSelectedFig(v - 1)
          }}
          style={{ flex: 1 }}
          marks={{ 1: '1', 5: '5' }}
        />
      </div>

      <Divider plain className="teaching-divider">摆姿势视角</Divider>
      <Segmented
        block
        size="small"
        value={editView}
        onChange={(v) => {
          setEditView(v as typeof editView)
          setViewLocked(false)
        }}
        options={[
          { label: '3D 自由', value: 'free' },
          { label: '正面', value: 'front' },
          { label: '左侧面', value: 'left' },
          { label: '右侧面', value: 'right' },
          { label: '俯视', value: 'top' },
        ]}
      />
      <Typography.Paragraph type="secondary" className="teaching-hint">
        每条手臂/腿只有肩·肘·腕 / 髋·膝·踝三个活动点，符合人体。按住圆点拖，圆点跟着鼠标走（比如拖脚踝=把小腿踢向鼠标处）；按住肩/髋/腰三个挂点改为调那段肢体指向。自由视角转到喜欢的角度后按空格（或点「锁止视角」按钮）冻住机位，之后随便改动作都不会误转视角。深度（前后）切到侧面视图补齐，画面下方会提示哪边是人物前方。
      </Typography.Paragraph>

      <Divider plain className="teaching-divider">躯干扭转（{FIGURE_LABELS[selectedFig]}）</Divider>
      <div className="teaching-row" onFocus={pushUndo}>
        <span className="teaching-label">肩相对腰</span>
        <Slider
          min={-180}
          max={180}
          step={5}
          value={torsoTwist}
          onChange={(v) => onTwistChange(v)}
          tooltip={{ formatter: (v) => `${v}°` }}
          style={{ flex: 1 }}
        />
        <InputNumber size="small" step={5} value={torsoTwist} onChange={onTwistChange} addonAfter="°" style={{ width: 96 }} />
      </div>
      <Typography.Paragraph type="secondary" className="teaching-hint">
        肩线相对腰线拧了多少度：正数 = 左肩向前（躯干向右转），负数相反。火柴人模式下躯干是立体盒（亮色面是正面），抓上圈四个黄色把手拖动即可转肩、拧躯干；切到「俯视」再拖把手就是纯扭转。
      </Typography.Paragraph>

      <Divider plain className="teaching-divider">从照片生成姿势</Divider>
      <div className="teaching-preset-grid">
        <Button size="small" type="primary" ghost icon={<PictureOutlined />} disabled={!ready} onClick={() => setPhotoOpen(true)}>
          照片生成姿势
        </Button>
      </div>
      <Typography.Paragraph type="secondary" className="teaching-hint">
        选一张动作照片（或 Ctrl+V 粘贴截图），在本机识别出关节后一键套用到当前人物，照片不会上传。拿不准的关节会标黄、保持原姿势，套用后照常拖拽微调，满意了「存当前姿势」。
      </Typography.Paragraph>

      <Divider plain className="teaching-divider">预设动作（套用到当前人物）</Divider>
      <div className="teaching-preset-grid">
        {POSE_PRESETS.map((p) => (
          <Button key={p.key} size="small" onClick={() => applyPreset(p.key)}>{p.label}</Button>
        ))}
      </div>

      <Divider plain className="teaching-divider">关键帧（先摆姿势再入轨）</Divider>
      <div className="teaching-preset-grid">
        <Button size="small" type="primary" onClick={addKeyframe}>添加关键帧</Button>
        <Button size="small" onClick={replaceKeyframe} disabled={selFrame == null}>替换选中帧</Button>
        <Button size="small" onClick={() => gotoFrame(selFrame ?? 0)} disabled={selFrame == null || !curTrack.frames.length}>查看选中帧</Button>
        <Button size="small" danger onClick={deleteKeyframe} disabled={selFrame == null}>删除选中帧</Button>
      </div>
      <div className="teaching-row" style={{ marginTop: 8 }}>
        <span className="teaching-label">每段时长</span>
        <InputNumber
          size="small"
          min={200}
          max={5000}
          step={100}
          addonAfter="ms"
          value={curTrack.segMs}
          onChange={(v) => {
            const seg = Math.max(200, Math.min(5000, v ?? DEFAULT_SEG_MS))
            setTracks((prev) => prev.map((t, i) => (i === selectedFig ? { ...t, segMs: seg } : t)))
          }}
        />
        <Button size="small" onClick={clearTrack} disabled={!curTrack.frames.length}>清空轨道</Button>
      </div>
      <Typography.Paragraph type="secondary" className="teaching-hint">
        当前轨道 {curTrack.frames.length} 帧{curTrack.frames.length >= 2 ? `，时长约 ${fmtTime((curTrack.frames.length - 1) * curTrack.segMs)}` : '（再添一帧即可播放）'}；点下方时间轴圆点选中某帧后可替换/删除。
      </Typography.Paragraph>

      <Divider plain className="teaching-divider">姿势管理</Divider>
      <Space wrap>
        <Tooltip title="撤销上一次姿势/轨道改动（Ctrl+Z）">
          <Button size="small" icon={<UndoOutlined />} onClick={undo} disabled={undoDepth === 0}>撤销</Button>
        </Tooltip>
        <Tooltip title="恢复被撤销的改动（Ctrl+Shift+Z）">
          <Button size="small" icon={<RedoOutlined />} onClick={redo} disabled={redoDepth === 0}>恢复</Button>
        </Tooltip>
      </Space>
      <div className="teaching-row" style={{ marginTop: 8 }}>
        <span className="teaching-label">复制姿势到</span>
        <Select
          size="small"
          style={{ width: 96 }}
          placeholder="人物"
          value={copyTarget < figCount && copyTarget !== selectedFig ? copyTarget : undefined}
          onChange={setCopyTarget}
          options={FIGURE_LABELS.slice(0, figCount).map((label, i) => ({ label, value: i })).filter((o) => o.value !== selectedFig)}
        />
        <Button size="small" onClick={copyPose}>复制</Button>
      </div>
      {selectedJoint && jointLabel && jointDelta && (
        <>
          <Divider plain className="teaching-divider">关节数值（{jointLabel}，度）</Divider>
          <div className="teaching-joint-inputs" onFocus={pushUndo}>
            <span className="teaching-label">X 前后</span>
            <InputNumber size="small" step={5} value={Math.round(jointDelta[0] * 10) / 10} onChange={(v) => onJointDeltaInput(0, v)} />
            <span className="teaching-label">Y 转身</span>
            <InputNumber size="small" step={5} value={Math.round(jointDelta[1] * 10) / 10} onChange={(v) => onJointDeltaInput(1, v)} />
            <span className="teaching-label">Z 侧向</span>
            <InputNumber size="small" step={5} value={Math.round(jointDelta[2] * 10) / 10} onChange={(v) => onJointDeltaInput(2, v)} />
          </div>
        </>
      )}
    </>
  )

  const fightTab = (
    <>
      <Divider plain className="teaching-divider" style={{ marginTop: 0 }}>站位与朝向（{FIGURE_LABELS[selectedFig]}）</Divider>
      <Typography.Paragraph type="secondary" className="teaching-hint" style={{ marginTop: 0 }}>
        在场景里直接拖动人模身体即可移动站位（拖关节是转骨骼，拖身体是移动）。
      </Typography.Paragraph>
      <div className="teaching-nudge">
        <Button size="small" onClick={() => nudge('fwd')} className="teaching-nudge-up">前进</Button>
        <div className="teaching-nudge-mid">
          <Button size="small" onClick={() => nudge('left')}>左移</Button>
          <Button size="small" onClick={() => nudge('back')}>后退</Button>
          <Button size="small" onClick={() => nudge('right')}>右移</Button>
        </div>
        <div className="teaching-row">
          <span className="teaching-label">朝向</span>
          <Button size="small" icon={<LeftOutlined />} onClick={() => rotateFacing(-45)} />
          <InputNumber size="small" min={0} max={359} step={15} value={curState.facingDeg} onChange={(v) => setStates((prev) => prev.map((s, i) => (i === selectedFig ? { ...s, facingDeg: v ?? 0 } : s)))} />
          <Button size="small" icon={<RightOutlined />} onClick={() => rotateFacing(45)} />
        </div>
        <div className="teaching-row">
          <span className="teaching-label">起始延迟</span>
          <InputNumber size="small" min={0} max={10} step={0.5} value={curState.delayMs / 1000} onChange={setDelay} addonAfter="秒" />
        </div>
      </div>

      <Divider plain className="teaching-divider">攻击与接触分析</Divider>
      <div className="teaching-row">
        <span className="teaching-label">攻击端（{FIGURE_LABELS[selectedFig]}）</span>
        <Select size="small" style={{ width: 90 }} value={limb} onChange={setLimb}
          options={ATTACK_LIMBS.map((l) => ({ label: l.label, value: l.key }))} />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">目标人物</span>
        <Select size="small" style={{ width: 120 }} allowClear placeholder="不分析接触" value={targetFig} onChange={(v) => setTargetFig(v ?? null)}
          options={FIGURE_LABELS.slice(0, figCount).map((label, i) => ({ label, value: i })).filter((o) => o.value !== selectedFig)} />
      </div>
      {targetFig != null && (
        <div className="teaching-target-grid">
          {TARGET_DEFS.map((d) => (
            <Checkbox
              key={d.key}
              checked={targetKeys.includes(d.key)}
              onChange={(e) =>
                setTargetKeys((prev) => (e.target.checked ? [...prev, d.key] : prev.filter((k) => k !== d.key)))
              }
            >
              {d.label}
            </Checkbox>
          ))}
        </div>
      )}
      <div className="teaching-row">
        <span className="teaching-label">攻击轨迹线</span>
        <Switch size="small" checked={showTrail} onChange={setShowTrail} />
        <Button size="small" onClick={() => engineRef.current?.clearTrail()}>清除轨迹</Button>
      </div>
      <Typography.Paragraph type="secondary" className="teaching-hint">
        目标点为红色圆点；播放或拖动时攻击端走过的地方画出橙色轨迹线，攻击端碰到目标点（0.18m 内）该点变绿。
      </Typography.Paragraph>
      <div className="teaching-hud-info">
        <span>双方距离：{hud.distance ?? (targetFig != null ? '—' : '未选择目标')}</span>
        {hud.contact && <span className="teaching-hud-hit">✓ {hud.contact}</span>}
      </div>

      <Divider plain className="teaching-divider">教学标注</Divider>
      <Input
        size="small"
        placeholder="标注文字，如：支撑腿、髋部转动"
        value={annText}
        onChange={(e) => setAnnText(e.target.value)}
        style={{ marginBottom: 8 }}
        onPressEnter={placing ? undefined : startPlacing}
      />
      {placing ? (
        <Button size="small" type="primary" block onClick={cancelPlacing}>点场景中的位置放置（点此取消）</Button>
      ) : (
        <Button size="small" block onClick={startPlacing}>添加标注到场景</Button>
      )}
      {anns.length > 0 && (
        <div className="teaching-ann-list">
          {anns.map((a) => (
            <div key={a.id} className="teaching-ann-item">
              <span className="teaching-ann-text">{a.text}</span>
              <Button size="small" type="link" danger onClick={() => removeAnn(a.id)}>删除</Button>
            </div>
          ))}
        </div>
      )}
    </>
  )

  const showTab = (
    <>
      <div className="teaching-row">
        <span className="teaching-label">显示模式</span>
        <Segmented
          size="small"
          value={stickMode ? 'stick' : 'mannequin'}
          onChange={(v) => setStickMode(v === 'stick')}
          options={[{ label: '人模', value: 'mannequin' }, { label: '火柴人', value: 'stick' }]}
        />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">躯干立体盒</span>
        <Switch size="small" checked={torsoBox} onChange={setTorsoBox} disabled={!stickMode} />
        <Typography.Text type="secondary" className="teaching-inline-note">火柴人模式下生效</Typography.Text>
      </div>
      <div className="teaching-row">
        <span className="teaching-label">显示肢体线条</span>
        <Switch size="small" checked={showLines} onChange={setShowLines} />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">显示关节点</span>
        <Switch size="small" checked={showJoints} onChange={setShowJoints} />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">显示关节角度</span>
        <Switch size="small" checked={angleLabels} onChange={setAngleLabels} />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">骨骼颜色</span>
        <ColorPicker size="small" value={accentHex} onChange={(c) => setAccentHex(c.toHexString())} disabledAlpha />
      </div>
      <div className="teaching-row">
        <span className="teaching-label">关节大小</span>
        <Slider min={0.5} max={2} step={0.1} value={jointScale} onChange={setJointScale} style={{ flex: 1 }} />
      </div>
      <Divider plain className="teaching-divider">视角</Divider>
      <Space wrap>
        <Button size="small" onClick={() => applyView('front')}>正面</Button>
        <Button size="small" onClick={() => applyView('side')}>侧面</Button>
        <Button size="small" onClick={() => applyView('back')}>背面</Button>
        <Button size="small" onClick={() => applyView('home')}>默认</Button>
      </Space>
      <Typography.Paragraph type="secondary" className="teaching-hint">
        3D 自由档：空白处拖动旋转视角、滚轮缩放、右键平移；可随时暂停在任意节点讲解。2D 档视角锁定、只拖关节；点这里的视角按钮会切回 3D 自由档。
      </Typography.Paragraph>
    </>
  )

  const tplTab = (
    <>
      <Divider plain className="teaching-divider" style={{ marginTop: 0 }}>保存模板 / 项目</Divider>
      <Input size="small" placeholder="模板名称，如：横踢分解" value={projName} onChange={(e) => setProjName(e.target.value)} style={{ marginBottom: 8 }} />
      <Space wrap style={{ marginBottom: 8 }}>
        <Button size="small" onClick={savePoseTpl}>存当前姿势</Button>
        <Button size="small" type="primary" onClick={saveSceneTpl}>存完整场景</Button>
      </Space>
      <Space wrap style={{ marginBottom: 8 }}>
        <Button size="small" onClick={() => exportJson(buildProject('scene'), projName.trim() || '教学演示项目')}>导出 JSON</Button>
        <label className="teaching-import-btn">
          <input type="file" accept=".json,application/json" hidden onChange={(e) => { const f = e.target.files?.[0]; if (f) onImportFile(f); e.target.value = '' }} />
          <Button size="small">导入 JSON</Button>
        </label>
      </Space>
      <Divider plain className="teaching-divider">已保存（本机浏览器）</Divider>
      {projects.length === 0 && (
        <Typography.Paragraph type="secondary" className="teaching-hint">
          还没有保存的模板。摆好姿势后「存当前姿势」，或搭好攻防场景后「存完整场景」，下次进来一键还原。
        </Typography.Paragraph>
      )}
      <List
        size="small"
        dataSource={projects}
        renderItem={(item) => (
          <List.Item
            actions={[
              <Button key="load" size="small" type="link" onClick={() => loadProject(item)}>载入</Button>,
              <Button key="del" size="small" type="link" danger onClick={() => deleteTpl(item.id)}>删除</Button>,
            ]}
          >
            <List.Item.Meta
              title={<span className="teaching-tpl-name">{item.name}<Tag style={{ marginLeft: 6 }} color={item.kind === 'scene' ? 'blue' : 'default'}>{item.kind === 'scene' ? '场景' : '姿势'}</Tag></span>}
              description={new Date(item.createdAt).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })}
            />
          </List.Item>
        )}
      />
    </>
  )

  return (
    <div className="teaching-page">
      <Card className="teaching-panel" title="教学演示" size="small">
        <div className="teaching-panel-body">
          <Tabs size="small" items={[
            { key: 'pose', label: '动作', children: poseTab },
            { key: 'fight', label: '攻防', children: fightTab },
            { key: 'show', label: '显示', children: showTab },
            { key: 'tpl', label: '模板', children: tplTab },
          ]} />
        </div>
        <div className="teaching-actions">
          <Button size="small" icon={<DownloadOutlined />} onClick={downloadShot} disabled={!ready}>截图</Button>
          {recordingSupported && (
            <Button size="small" danger={recording} icon={recording ? undefined : <PlayCircleOutlined />} onClick={startRecording} disabled={recording}>
              {recording ? '录制中…' : '录制视频'}
            </Button>
          )}
          <Tooltip title="恢复全部人模初始站姿、站位与默认视角">
            <Button size="small" icon={<RedoOutlined />} onClick={resetAll} disabled={!ready}>重置</Button>
          </Tooltip>
        </div>
      </Card>

      <div className={`teaching-scene ${fullscreen ? 'is-fullscreen' : ''}`} ref={sceneRef}>
        <div className="teaching-canvas-host" ref={hostRef}>
          {!ready && !loadError && (
            <div className="teaching-loading"><Spin tip="正在加载 3D 人模…" /></div>
          )}
          {loadError && <Alert className="teaching-load-error" type="error" showIcon message={loadError} />}
          {(hud.distance || hud.contact) && (
            <div className="teaching-hud">
              {hud.distance && <span>距离 {hud.distance}</span>}
              {hud.contact && <span className="teaching-hud-hit">✓ {hud.contact}</span>}
            </div>
          )}
          {viewHud && <div className="teaching-viewhud">{viewHud}</div>}
          <div className="teaching-scene-tools">
            {editView === 'free' && (
              <Tooltip title="锁定当前机位，拖关节不会再误转视角；按空格键随时切换">
                <Button
                  size="small"
                  className={viewLocked ? 'teaching-lock-on' : 'teaching-lock-btn'}
                  icon={viewLocked ? <LockOutlined /> : <UnlockOutlined />}
                  onClick={toggleLock}
                >
                  {viewLocked ? '解锁视角' : '锁止视角'}
                </Button>
              </Tooltip>
            )}
            {fullscreenSupported && (
              <Button
                size="small"
                icon={fullscreen ? <FullscreenExitOutlined /> : <FullscreenOutlined />}
                onClick={toggleFullscreen}
              >
                {fullscreen ? '退出全屏' : '全屏'}
              </Button>
            )}
          </div>
        </div>

        <div className="teaching-timeline">
          <Tooltip title={playing ? '暂停' : '播放（先添加关键帧）'}>
            <Button
              size="small"
              type="primary"
              icon={playing ? <PauseCircleOutlined /> : <PlayCircleOutlined />}
              onClick={togglePlay}
              disabled={!ready}
            />
          </Tooltip>
          <Tooltip title="上一帧">
            <Button size="small" icon={<LeftOutlined />} onClick={() => stepFrame(-1)} disabled={!ready || !curTrack.frames.length} />
          </Tooltip>
          <Tooltip title="下一帧">
            <Button size="small" icon={<RightOutlined />} onClick={() => stepFrame(1)} disabled={!ready || !curTrack.frames.length} />
          </Tooltip>
          <Select size="small" value={speed} onChange={setSpeed} style={{ width: 82 }}
            options={[0.25, 0.5, 1, 1.5, 2, 3].map((s) => ({ label: `${s}x`, value: s }))} />
          <span className="teaching-timeline-label">循环</span>
          <Switch size="small" checked={loopOn} onChange={setLoopOn} />
          <span className="teaching-time">{fmtTime(tMs)} / {fmtTime(duration)}</span>
          <div className="teaching-track">
            <Slider
              min={0}
              max={Math.max(duration, 1)}
              step={10}
              value={Math.min(tMs, Math.max(duration, 1))}
              onChange={scrub}
              disabled={duration <= 0}
              tooltip={{ formatter: (v) => fmtTime(Number(v)) }}
            />
            {duration > 0 && (
              <div className="teaching-ticks">
                {tickTimes.map((t, i) => (
                  <span
                    key={i}
                    className={`teaching-tick ${selFrame === i ? 'is-active' : ''}`}
                    style={{ left: `${(t / duration) * 100}%` }}
                    title={`第 ${i + 1} 帧 ${fmtTime(t)}`}
                    onClick={() => gotoFrame(i)}
                  />
                ))}
              </div>
            )}
          </div>
        </div>
      </div>

      <PhotoPoseModal
        open={photoOpen}
        figLabel={FIGURE_LABELS[selectedFig]}
        onClose={() => setPhotoOpen(false)}
        onApply={applyPhoto}
      />
    </div>
  )
}
