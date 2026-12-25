/**
 * 篝火晚会活动页（v2.3.1，PRD 4.17）：限时的全屏活动展示。
 * 火焰全程 CSS/SVG 绘制（无图片/GIF）：分层火舌 transform 抖动 + 火星粒子上升，
 * 只有 transform/opacity 动画、无脚本循环，手机端也省电流畅（PRD 4.17 规则 3）。
 * 柴火声为本地合成的 24 秒无缝循环（web/public/audio/bonfire-crackle.m4a，约 160KB），
 * 进页自动播放（浏览器放行失败时显示提示，点喇叭再开），路由离开即卸载停声。
 */
import { useEffect, useMemo, useRef, useState } from 'react'
import type { CSSProperties } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import {
  ArrowLeftOutlined, AudioMutedOutlined, AudioOutlined,
  FullscreenExitOutlined, FullscreenOutlined,
} from '@ant-design/icons'
import { useAuthStore } from '@/stores/auth'
import { useActivityStore } from '@/stores/activity'
import './bonfire.css'

/** 火星粒子数：12–14 颗在视觉密度与性能间的平衡（都是 transform/opacity 合成层动画） */
const EMBER_COUNT = 14

export default function Bonfire() {
  const navigate = useNavigate()
  const role = useAuthStore((s) => s.user?.role)
  const { visible, loaded, title, load } = useActivityStore()

  const audioRef = useRef<HTMLAudioElement | null>(null)
  const soundOnRef = useRef(false)
  const [soundOn, setSoundOn] = useState(false)
  const [soundBlocked, setSoundBlocked] = useState(false)
  const [isFullscreen, setIsFullscreen] = useState(false)
  const pageRef = useRef<HTMLDivElement | null>(null)

  // 直达 URL 也要先确认自己有权看：配置关了或角色不在开放名单，回各自首页
  useEffect(() => {
    load()
  }, [load])

  // 柴火声：SPA 内跳转过来时用户刚点击过页面，自动播放通常被放行；被拦就提示点喇叭开启
  useEffect(() => {
    const audio = new Audio('/audio/bonfire-crackle.m4a')
    audio.loop = true
    audio.volume = 0.55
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
      pageRef.current?.requestFullscreen().catch(() => undefined)
    }
  }

  const goBack = () => {
    // 直接刷新进本页时没有上一页可回，兜底回各端首页
    if (window.history.length > 1) {
      navigate(-1)
    } else {
      navigate(role === 'STUDENT' ? '/h5/home' : '/', { replace: true })
    }
  }

  // 火星粒子：负 animation-delay 让进场时就在半途，看不出「一起起飞」的整齐感
  const embers = useMemo(
    () =>
      Array.from({ length: EMBER_COUNT }, (_, i) => {
        const size = 2 + Math.random() * 4
        return {
          key: i,
          size,
          left: 42 + Math.random() * 16,
          dx: (Math.random() - 0.5) * 90,
          duration: 2.6 + Math.random() * 2.2,
          delay: -Math.random() * 4.5,
          color: Math.random() > 0.5 ? '#ffb347' : '#ff7a1a',
        }
      }),
    [],
  )

  if (loaded && !visible) {
    return <Navigate to={role === 'STUDENT' ? '/h5/home' : '/'} replace />
  }

  return (
    <div className="bonfire-page" ref={pageRef}>
      {/* 夜空：星星两层交替闪烁 + 月亮 */}
      <div className="bonfire-stars" aria-hidden />
      <div className="bonfire-stars bonfire-stars-slow" aria-hidden />
      <div className="bonfire-moon" aria-hidden />

      {/* 活动标题（超管可配） */}
      <h1 className="bonfire-title">{title}</h1>

      {/* 篝火舞台：天空光晕 → 地面火光 → 火堆 → 火舌 → 火星 */}
      <div className="bonfire-sky-glow" aria-hidden />
      <div className="bonfire-ground" aria-hidden />
      <div className="bonfire-ground-light" aria-hidden />
      <div className="bonfire-stage" aria-hidden>
        <div className="bonfire-logs">
          <svg viewBox="0 0 240 90" width="100%" height="100%">
            <ellipse cx="120" cy="84" rx="96" ry="8" fill="#000" opacity="0.4" />
            {/* 交叉的两根柴 */}
            <g transform="rotate(-13 120 70)">
              <rect x="52" y="62" width="136" height="17" rx="8.5" fill="#5d3d22" stroke="#3a2716" strokeWidth="2" />
              <ellipse cx="188" cy="70.5" rx="5" ry="8.5" fill="#c99e63" stroke="#8a6437" strokeWidth="1.5" />
            </g>
            <g transform="rotate(11 120 70)">
              <rect x="62" y="70" width="124" height="15" rx="7.5" fill="#523320" stroke="#382614" strokeWidth="2" />
              <ellipse cx="62" cy="77.5" rx="4.5" ry="7.5" fill="#b98d55" stroke="#8a6437" strokeWidth="1.5" />
            </g>
            {/* 前面横放的小柴与石圈 */}
            <rect x="86" y="78" width="76" height="11" rx="5.5" fill="#63421f" stroke="#3a2716" strokeWidth="1.5" />
            <ellipse cx="44" cy="82" rx="10" ry="5.5" fill="#494953" />
            <ellipse cx="196" cy="82" rx="10" ry="5.5" fill="#44444e" />
            <ellipse cx="70" cy="85" rx="8" ry="4.5" fill="#3f3f49" />
            <ellipse cx="170" cy="85" rx="8" ry="4.5" fill="#4c4c57" />
          </svg>
        </div>
        <div className="flame flame-flank" />
        <div className="flame flame-outer" />
        <div className="flame flame-mid" />
        <div className="flame flame-inner" />
        <div className="flame flame-core" />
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

      {/* 右上角控制区：返回 / 柴火声 / 全屏 */}
      <div className="bonfire-controls">
        <button type="button" className="bonfire-btn" aria-label="返回" title="返回" onClick={goBack}>
          <ArrowLeftOutlined />
        </button>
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

      {/* 自动播放被浏览器拦下时的轻提示（点喇叭即开，提示消失） */}
      {soundBlocked && <div className="bonfire-hint">点右上角喇叭，开启柴火燃烧声 🔊</div>}
    </div>
  )
}
