/** 品牌标（v2.1.1，PRD 5.1）：蓝紫渐变圆角块 + 运动人形剪影（跆拳道踢腿，Material Icons，
 *  Apache 2.0 许可）——系统以跆拳道/柔道等运动培训为主，原来的准星图标与业务无关联 */
type Props = { size?: number; style?: React.CSSProperties }

export default function BrandLogo({ size = 32, style }: Props) {
  return (
    <span className="logo-chip" style={{ width: size, height: size, fontSize: size * 0.6, ...style }}>
      <svg
        viewBox="0 -960 960 960"
        width="1em"
        height="1em"
        fill="currentColor"
        aria-hidden="true"
        style={{ display: 'block' }}
      >
        <path d="m400-80-20-360-127-73-14 52 81 141-69 40-99-170 48-172 230-132-110-110 56-56 184 183-144 83 48 42 328-268 48 56-340 344-20 400h-80ZM200-680q-33 0-56.5-23.5T120-760q0-33 23.5-56.5T200-840q33 0 56.5 23.5T280-760q0 33-23.5 56.5T200-680Z" />
      </svg>
    </span>
  )
}
