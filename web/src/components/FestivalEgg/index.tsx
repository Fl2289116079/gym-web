/** 节日彩蛋（PRD 4.16，v2.3.0）：节日当天登录后自动播放的开场动画 + 当天轻氛围层 + 右上角开关。
 *  挂在两个 Layout（守卫内，必然已登录；登录页不触发）。纯 CSS transform/opacity 动画，
 *  粒子播完即卸载；氛围层 pointer-events: none，不挡点击/滚动/学员端下拉刷新。
 *  节日与日期配置见 config/festivals.ts；localStorage 标记沿用全站 gym- 前缀并带日期后缀。 */
import { useEffect, useMemo, useRef, useState } from 'react'
import dayjs from 'dayjs'
import { resolveFestival, type FestivalConfig } from '@/config/festivals'

const introKeyOf = (id: string, day: string) => `gym-festival-intro-${id}-${day}`
const ambientOffKeyOf = (day: string) => `gym-festival-ambient-off-${day}`

/** 开场动画时长轴（ms）：5.4s 开始淡出、6.1s 卸载（与 index.css 的 keyframes 时长对应） */
const FADE_AT = 5400
const UNMOUNT_AT = 6100

interface Particle {
  emoji: string
  left: number
  size: number
  duration: number
  delay: number
  swayDuration: number
  opacity: number
}

function makeParticles(
  count: number,
  pool: string[],
  o: { minDuration: number; maxDuration: number; maxDelay: number; minSize: number; maxSize: number; minOpacity: number; maxOpacity: number },
): Particle[] {
  const rand = (min: number, max: number) => min + Math.random() * (max - min)
  return Array.from({ length: count }, () => ({
    emoji: pool[Math.floor(Math.random() * pool.length)],
    left: rand(0, 98),
    size: Math.round(rand(o.minSize, o.maxSize)),
    duration: rand(o.minDuration, o.maxDuration),
    // 氛围层用负延迟（infinite 循环从动画中段起播，粒子一挂载就已在屏上）
    delay: rand(-o.maxDelay, o.maxDelay),
    swayDuration: rand(1.8, 3.2),
    opacity: rand(o.minOpacity, o.maxOpacity),
  }))
}

/** 单个粒子：外层下落、内层左右摆（时长/位置随机，样式见 index.css festival-*） */
function Flake({ p }: { p: Particle }) {
  return (
    <span
      className="festival-flake"
      style={{
        left: `${p.left}vw`,
        fontSize: p.size,
        opacity: p.opacity,
        animationDuration: `${p.duration}s`,
        animationDelay: `${p.delay}s`,
      }}
    >
      <span className="festival-flake-sway" style={{ animationDuration: `${p.swayDuration}s` }}>{p.emoji}</span>
    </span>
  )
}

export default function FestivalEgg() {
  // 挂载时刻判定一次：无节日整天不渲染；跨天靠刷新取新日期（布局通常不会跨天不刷）
  const festival = useMemo(() => resolveFestival(), [])
  // 系统「减弱动态效果」：开场动画与氛围层都不渲染（PRD 4.16 规则 4）
  const reducedMotion = useMemo(
    () => typeof window !== 'undefined' && window.matchMedia('(prefers-reduced-motion: reduce)').matches,
    [],
  )
  const today = useMemo(() => dayjs().format('YYYY-MM-DD'), [])
  // ?festival=<id> 自测参数（PRD 4.16 规则 5）：忽略日期与已播标记，可反复重播
  const debug = useMemo(() => new URLSearchParams(window.location.search).has('festival'), [])

  // 清理非当天的过期标记，防 localStorage 堆积（隐私模式下读取失败就静默跳过）
  useEffect(() => {
    if (!festival) return
    try {
      const stale: string[] = []
      for (let i = 0; i < localStorage.length; i++) {
        const k = localStorage.key(i)
        if (k && k.startsWith('gym-festival-') && !k.endsWith(today)) stale.push(k)
      }
      stale.forEach((k) => localStorage.removeItem(k))
    } catch { /* localStorage 不可用时彩蛋静默降级 */ }
  }, [festival, today])

  const [introPhase, setIntroPhase] = useState<'idle' | 'playing' | 'fading'>('idle')
  const introStarted = useRef(false)
  // 开场动画当天只播一次：进组件即写标记（StrictMode 双挂载、中途关页都不会重播）
  useEffect(() => {
    if (!festival || reducedMotion || introStarted.current) return
    let played = false
    try { played = !!localStorage.getItem(introKeyOf(festival.id, today)) } catch { /* ignore */ }
    if (!debug && played) return
    introStarted.current = true
    try { localStorage.setItem(introKeyOf(festival.id, today), '1') } catch { /* ignore */ }
    setIntroPhase('playing')
  }, [festival, reducedMotion, today, debug])

  // 时长轴按相位各挂各的定时器：不能在 playing 里同时挂两个——
  // t1 触发相位切换会让 effect 重跑并把 t2 一并清掉，overlay 淡出后永远不卸载，
  // 变成透明的全屏点击拦截层（实测踩过）
  useEffect(() => {
    if (introPhase === 'playing') {
      const t = setTimeout(() => setIntroPhase('fading'), FADE_AT)
      return () => clearTimeout(t)
    }
    if (introPhase === 'fading') {
      const t = setTimeout(() => setIntroPhase('idle'), UNMOUNT_AT - FADE_AT)
      return () => clearTimeout(t)
    }
  }, [introPhase])

  // 氛围层：默认开，用户关闭后当天不再自动出现（debug 自测时忽略关闭标记）
  const [ambientOn, setAmbientOn] = useState(() => {
    if (!festival || reducedMotion) return false
    if (debug) return true
    try { return localStorage.getItem(ambientOffKeyOf(today)) === null } catch { return true }
  })
  const toggleAmbient = () => {
    setAmbientOn((on) => {
      const next = !on
      try {
        if (next) localStorage.removeItem(ambientOffKeyOf(today))
        else localStorage.setItem(ambientOffKeyOf(today), '1')
      } catch { /* ignore */ }
      return next
    })
  }

  const introParticles = useMemo(
    () => (festival ? makeParticles(30, festival.particles, { minDuration: 2.8, maxDuration: 5.2, maxDelay: 2, minSize: 13, maxSize: 24, minOpacity: 0.7, maxOpacity: 0.95 }) : []),
    [festival],
  )
  const ambientParticles = useMemo(
    () => (festival ? makeParticles(12, festival.particles, { minDuration: 9, maxDuration: 16, maxDelay: 10, minSize: 11, maxSize: 16, minOpacity: 0.3, maxOpacity: 0.5 }) : []),
    [festival],
  )

  if (!festival || reducedMotion) return null
  const f: FestivalConfig = festival

  return (
    <>
      {/* 当天轻氛围层：纯装饰、不拦截交互，层级低于弹窗抽屉（PRD 4.16 规则 3） */}
      {ambientOn && (
        <div className="festival-ambient" aria-hidden>
          {ambientParticles.map((p, i) => <Flake key={i} p={p} />)}
        </div>
      )}
      {/* 右上角氛围开关：仅节日当天出现；关闭后变淡保留以便再开。top 72px 避让两端顶栏 */}
      <button
        type="button"
        className={`festival-toggle${ambientOn ? '' : ' festival-toggle-off'}`}
        title={ambientOn ? `关闭「${f.name}」氛围` : `开启「${f.name}」氛围`}
        aria-label={ambientOn ? `关闭「${f.name}」氛围` : `开启「${f.name}」氛围`}
        onClick={toggleAmbient}
      >
        {f.emoji}
      </button>
      {introPhase !== 'idle' && (
        <div
          className={`festival-overlay${introPhase === 'fading' ? ' festival-overlay-out' : ''}`}
          onClick={() => setIntroPhase('idle')}
        >
          <div className="festival-overlay-snow" aria-hidden>
            {introParticles.map((p, i) => <Flake key={i} p={p} />)}
          </div>
          {/* 卡片自身穿透点击，点卡片任意处同样跳过 */}
          <div className="festival-card" style={{ borderColor: f.accentColor }}>
            <div className="festival-card-emoji">{f.emoji}</div>
            <div className="festival-card-title" style={{ color: f.accentColor }}>{f.name}</div>
            <div className="festival-card-greeting">{f.greeting}</div>
          </div>
          <button type="button" className="festival-skip" aria-label="跳过节日动画" onClick={() => setIntroPhase('idle')}>
            ✕
          </button>
        </div>
      )}
    </>
  )
}
