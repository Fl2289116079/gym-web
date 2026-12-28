/** 教学演示（FR-20，v2.5.0）：关键帧轨道数据与采样。
 *  轨道 = 均匀时间段的关键帧序列：相邻两帧之间按 segMs 平滑插值（smoothstep + 逐关节 slerp），
 *  每具人物一条轨道，全局播放时钟减去各具「起始延迟」得到局部时间——以此表达攻防先后顺序 */
import type { FigureRig, Pose } from './rig'

/** 一具人物的动作轨道：frames[i] 与 frames[i+1] 之间耗时 segMs */
export interface FigTrack {
  segMs: number
  frames: Pose[]
}

export const DEFAULT_SEG_MS = 1000

/** 单条轨道时长（0 或 1 帧 = 静止姿势，不产生时长） */
export function trackMs(track: FigTrack | undefined): number {
  if (!track || track.frames.length < 2) return 0
  return (track.frames.length - 1) * track.segMs
}

/** 整个项目时长 = max(各具 起始延迟 + 轨道时长) */
export function projectDurationMs(tracks: (FigTrack | undefined)[], delaysMs: number[]): number {
  let d = 0
  tracks.forEach((t, i) => {
    d = Math.max(d, (delaysMs[i] ?? 0) + trackMs(t))
  })
  return d
}

/** 把某具人物摆到其轨道在 localMs 时刻的姿势（不修改轨道数据）。
 *  localMs < 0（还没轮到它出场）摆第一帧；超出末尾停在最后一帧 */
export function applyTrackAt(fig: FigureRig, track: FigTrack | undefined, localMs: number): void {
  if (!track || track.frames.length === 0) {
    fig.resetPose()
    return
  }
  if (track.frames.length === 1 || localMs <= 0) {
    fig.applyPose(track.frames[0])
    return
  }
  const total = trackMs(track)
  const u = (Math.min(localMs, total)) / track.segMs
  const i = Math.min(Math.floor(u), track.frames.length - 2)
  const f = u - i
  const eased = f * f * (3 - 2 * f)
  fig.lerpPose(track.frames[i], track.frames[i + 1], eased)
}

/** 轨道各关键帧在「全局时间轴」上的时刻（含该具的起始延迟），时间轴刻度与逐帧步进用 */
export function frameTimesMs(track: FigTrack | undefined, delayMs: number): number[] {
  if (!track) return []
  return track.frames.map((_, i) => delayMs + i * track.segMs)
}
