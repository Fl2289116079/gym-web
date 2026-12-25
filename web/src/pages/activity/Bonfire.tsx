/**
 * 篝火晚会活动页（v2.3.2 改版，PRD 4.17）：限时的活动展示。
 * v2.3.1 → v2.3.2 按用户反馈调整：
 * ① 不再是一点开就全屏——页面在管理端/H5 布局内以整幅场景卡呈现，
 *    右上角「全屏」按钮（浏览器 Fullscreen API）进入全屏沉浸模式，Esc 或再点一次退出；
 * ② 火焰重绘：多根独立火舌 + 烧红炭床 + 白炽火心，各舌不同节奏摆动，去「气球感」；
 * ③ 柴火声 v2：爆裂密度加倍、含连响串与低频闷响，炭火嘶声垫底（更噼里啪啦）。
 * 全部动画只有 transform/opacity 合成层动画（无图片/GIF/脚本循环），尺寸 vmin 手机自适应。
 */
import { useEffect, useMemo, useRef, useState } from 'react'
import type { CSSProperties } from 'react'
import { Navigate } from 'react-router-dom'
import { AudioMutedOutlined, AudioOutlined, FullscreenExitOutlined, FullscreenOutlined } from '@ant-design/icons'
import { useAuthStore } from '@/stores/auth'
import { useActivityStore } from '@/stores/activity'
import './bonfire.css'

/** 火星粒子数：18 颗（transform/opacity 合成层动画，密度与性能平衡） */
const EMBER_COUNT = 18

export default function Bonfire() {
  const role = useAuthStore((s) => s.user?.role)
  const { visible, loaded, title, load } = useActivityStore()

  const audioRef = useRef<HTMLAudioElement | null>(null)
  const soundOnRef = useRef(false)
  const [soundOn, setSoundOn] = useState(false)
  const [soundBlocked, setSoundBlocked] = useState(false)
  const [isFullscreen, setIsFullscreen] = useState(false)
  const sceneRef = useRef<HTMLDivElement | null>(null)

  // 直达 URL 也要先确认自己有权看：配置关了或角色不在开放名单，回各自首页
  useEffect(() => {
    load()
  }, [load])

  // 柴火声：SPA 内跳转过来时用户刚点击过页面，自动播放通常被放行；被拦就提示点喇叭开启
  useEffect(() => {
    const audio = new Audio('/audio/bonfire-crackle.m4a')
    audio.loop = true
    audio.volume = 0.6
    audioRef.current = audio
    audio
      .play()
      .then(() => {
        soundOnRef.current = true
        setSoundOn(true)
      })
      .catch(() => setSoundBlocked(true))
    return () => {
      audio.pause()
      audio.src = ''
      audioRef.current = null
    }
  }, [])

  // 切到后台暂停柴火声（省电也避免后台持续出声），回前台按原状态续播
  useEffect(() => {
    const onVisibility = () => {
      const audio = audioRef.current
      if (!audio) return
      if (document.hidden) {
        audio.pause()
      } else if (soundOnRef.current) {
        audio.play().catch(() => undefined)
      }
    }
    document.addEventListener('visibilitychange', onVisibility)
    return () => document.removeEventListener('visibilitychange', onVisibility)
  }, [])

  // 全屏按钮状态跟随系统 Esc 退出
  useEffect(() => {
    const onFsChange = () => setIsFullscreen(Boolean(document.fullscreenElement))
    document.addEventListener('fullscreenchange', onFsChange)
    return () => document.removeEventListener('fullscreenchange', onFsChange)
  }, [])

  // iOS Safari 的网页元素不支持 Fullscreen API：不支持就不显示按钮，避免点了没反应
  const fullscreenSupported = typeof document.documentElement?.requestFullscreen === 'function'

  const toggleSound = () => {
    const audio = audioRef.current
    if (!audio) return
    if (audio.paused) {
      audio
        .play()
        .then(() => {
          soundOnRef.current = true
          setSoundOn(true)
          setSoundBlocked(false)
        })
        .catch(() => undefined)
    } else {
      audio.pause()
      soundOnRef.current = false
      setSoundOn(false)
    }
  }

  const toggleFullscreen = () => {
    if (document.fullscreenElement) {
      document.exitFullscreen().catch(() => undefined)
    } else {
      // 全屏的是场景容器本身：进入后即「全屏火」，退出回到布局内页面
      sceneRef.current?.requestFullscreen().catch(() => undefined)
    }
  }

  // 火星粒子：负 animation-delay 让进场时就在半途，看不出「一起起飞」的整齐感
  const embers = useMemo(
    () =>
      Array.from({ length: EMBER_COUNT }, (_, i) => {
        const size = 2 + Math.random() * 3.5
        return {
          key: i,
          size,
          left: 40 + Math.random() * 20,
          dx: (Math.random() - 0.5) * 110,
          duration: 2.6 + Math.random() * 2.4,
          delay: -Math.random() * 5,
          color: Math.random() > 0.5 ? '#ffb347' : '#ff7a1a',
        }
      }),
    [],
  )

  if (loaded && !visible) {
    return <Navigate to={role === 'STUDENT' ? '/h5/home' : '/'} replace />
  }

  return (
    <div className="bonfire-scene" ref={sceneRef}>
      {/* 夜空：星星两层交替闪烁 + 月亮 */}
      <div className="bonfire-stars" aria-hidden />
      <div className="bonfire-stars bonfire-stars-slow" aria-hidden />
      <div className="bonfire-moon" aria-hidden />

      {/* 活动标题（超管可配） */}
      <h1 className="bonfire-title">{title}</h1>

      {/* 篝火：天空光晕 → 地面 → 地面火光 → 火堆舞台（火舌 + 炭床 + 火星） */}
      <div className="bonfire-sky-glow" aria-hidden />
      <div className="bonfire-ground" aria-hidden />
      <div className="bonfire-ground-light" aria-hidden />
      <div className="bonfire-stage" aria-hidden>
        <div className="bonfire-logs">
          <svg viewBox="0 0 260 96" width="100%" height="100%">
            <defs>
              <radialGradient id="emberGlow" cx="50%" cy="50%" r="50%">
                <stop offset="0%" stopColor="#ff8c1a" stopOpacity="0.55" />
                <stop offset="100%" stopColor="#ff5e00" stopOpacity="0" />
              </radialGradient>
            </defs>
            <ellipse cx="130" cy="90" rx="104" ry="7" fill="#000" opacity="0.42" />
            {/* 火堆中心的炭火红光，从柴缝里透出 */}
            <ellipse cx="130" cy="80" rx="62" ry="12" fill="url(#emberGlow)" />
            {/* 交叉的柴：两根斜搭 + 一根横压 + 一根炭化细枝 */}
            <g transform="rotate(-14 130 66)">
              <rect x="56" y="56" width="150" height="20" rx="10" fill="#4a2f18" stroke="#2e1c0d" strokeWidth="2" />
              {/* 炭化裂纹 */}
              <rect x="86" y="58" width="26" height="2.4" rx="1.2" fill="#ff8c1a" opacity="0.55" />
              <rect x="132" y="62" width="34" height="2.2" rx="1.1" fill="#ff6a00" opacity="0.45" />
              <ellipse cx="206" cy="66" rx="6" ry="10" fill="#caa06a" stroke="#8a5c30" strokeWidth="1.6" />
              <ellipse cx="206" cy="66" rx="2.6" ry="4.6" fill="#e8c58c" />
            </g>
            <g transform="rotate(11 130 72)">
              <rect x="66" y="64" width="136" height="17" rx="8.5" fill="#3e2812" stroke="#281a0b" strokeWidth="2" />
              <rect x="104" y="67" width="30" height="2.2" rx="1.1" fill="#ff7a1a" opacity="0.5" />
              <ellipse cx="66" cy="72.5" rx="5.2" ry="8.5" fill="#b98d55" stroke="#8a5c30" strokeWidth="1.5" />
              <ellipse cx="66" cy="72.5" rx="2.2" ry="3.8" fill="#dcb57e" />
            </g>
            {/* 横放的柴，带烧红的缝 */}
            <rect x="88" y="76" width="86" height="13" rx="6.5" fill="#573818" stroke="#331f0d" strokeWidth="1.6" />
            <rect x="100" y="78" width="20" height="2" rx="1" fill="#ff8c1a" opacity="0.6" />
            <rect x="136" y="80" width="24" height="2" rx="1" fill="#ff5e00" opacity="0.5" />
            {/* 斜插的炭化细枝 */}
            <g transform="rotate(38 176 70)">
              <rect x="170" y="52" width="9" height="36" rx="4.5" fill="#33210f" stroke="#22150a" strokeWidth="1.2" />
            </g>
            {/* 石圈 */}
            <ellipse cx="48" cy="86" rx="11" ry="6" fill="#494953" />
            <ellipse cx="212" cy="86" rx="11" ry="6" fill="#44444e" />
            <ellipse cx="76" cy="89" rx="8.5" ry="4.8" fill="#3f3f49" />
            <ellipse cx="184" cy="89" rx="8.5" ry="4.8" fill="#4c4c57" />
            <ellipse cx="130" cy="91" rx="9" ry="4.4" fill="#38383f" />
          </svg>
        </div>
        {/* 多根独立火舌：不同高度/相位/倾角，去「单气球」感 */}
        <div className="tongues">
          <div className="tongue t4" />
          <div className="tongue t5" />
          <div className="tongue t2" />
          <div className="tongue t3" />
          <div className="tongue t1" />
          <div className="tongue ti1" />
          <div className="tongue ti2" />
        </div>
        {/* 烧红的炭床压住火舌根部，火心最亮 */}
        <div className="fire-bed" />
        <div className="flame-core" />
        {embers.map((e) => (
          <span
            key={e.key}
            className="bonfire-ember"
            style={
              {
                width: e.size,
                height: e.size,
                left: `${e.left}%`,
                background: e.color,
                '--dx': `${e.dx}px`,
                animationDuration: `${e.duration}s`,
                animationDelay: `${e.delay}s`,
              } as CSSProperties
            }
          />
        ))}
      </div>

      {/* 右上角控制区：柴火声 / 全屏（页面已在布局内，无需返回钮） */}
      <div className="bonfire-controls">
        <button
          type="button"
          className={`bonfire-btn${soundOn ? '' : ' off'}`}
          aria-label={soundOn ? '关闭柴火声' : '开启柴火声'}
          title={soundOn ? '关闭柴火声' : '开启柴火声'}
          onClick={toggleSound}
        >
          {soundOn ? <AudioOutlined /> : <AudioMutedOutlined />}
        </button>
        {fullscreenSupported && (
          <button
            type="button"
            className="bonfire-btn"
            aria-label={isFullscreen ? '退出全屏' : '全屏'}
            title={isFullscreen ? '退出全屏' : '全屏'}
            onClick={toggleFullscreen}
          >
            {isFullscreen ? <FullscreenExitOutlined /> : <FullscreenOutlined />}
          </button>
        )}
      </div>

      {/* 自动播放被拦时的轻提示（点喇叭即开，提示消失） */}
      {soundBlocked && <div className="bonfire-hint">点右上角喇叭，开启柴火燃烧声 🔊</div>}
    </div>
  )
}
