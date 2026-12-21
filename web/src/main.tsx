import React, { useEffect } from 'react'
import ReactDOM from 'react-dom/client'
import { ConfigProvider, theme as antdTheme } from 'antd'
import type { ThemeConfig } from 'antd'
import zhCN from 'antd/locale/zh_CN'
import dayjs from 'dayjs'
import 'dayjs/locale/zh-cn'
import App from './App'
import { useIsMobile } from '@/utils/responsive'
import { useThemeStore } from '@/stores/theme'
import './index.css'

dayjs.locale('zh-cn')

/** 浅色主题 token：v2.0.0 视觉升级——Emaily 式柔和浅色 SaaS 风（PRD 5.1），
 *  业务规则与数据口径不变，只动主题层 */
const LIGHT_TOKEN: ThemeConfig['token'] = {
  colorPrimary: '#4F6BED',
  colorBgLayout: '#F6F7FB',
  colorText: '#26262E',
  colorTextSecondary: '#8A8FA3',
  colorBorderSecondary: '#EFF0F6',
  borderRadius: 10,
  // 弹层（下拉/浮层）用更柔和的投影，替代 antd 默认偏硬的阴影
  boxShadowSecondary: '0 4px 16px rgba(38, 46, 82, 0.10)',
}

/** 深色主题：只钉住主色/圆角/投影，底色、文字、边框全部交给 antd 暗色算法推导（PRD 5.1） */
const DARK_TOKEN: ThemeConfig['token'] = {
  colorPrimary: '#4F6BED',
  borderRadius: 10,
  boxShadowSecondary: '0 4px 16px rgba(0, 0, 0, 0.45)',
}

/** 菜单选中胶囊两种模式各自的配色：深色下浅蓝底太亮，换成半透明蓝 + 提亮的字色 */
const MENU_SELECTION: Record<'light' | 'dark', { itemSelectedBg: string; itemSelectedColor: string }> = {
  light: { itemSelectedBg: '#EAEFFE', itemSelectedColor: '#4F6BED' },
  dark: { itemSelectedBg: 'rgba(79, 107, 237, 0.28)', itemSelectedColor: '#9DB0FF' },
}

/** 卡片组件 token 单独提成常量：Root 里要按端合并内边距，直接从 components 索引会拿到可空类型 */
const CARD_COMPONENTS: NonNullable<ThemeConfig['components']>['Card'] = { borderRadiusLG: 14 }

/** 手机窄屏（PRD NFR-09）：表格行更紧凑，一屏多显示几行；指标数字略小，工作台半宽卡片里放得下金额 */
const MOBILE_COMPONENTS: ThemeConfig['components'] = {
  Table: { cellPaddingBlockMD: 8, cellPaddingInlineMD: 8 },
  Statistic: { contentFontSize: 20 },
}

function Root() {
  const isMobile = useIsMobile()
  const mode = useThemeStore((s) => s.mode)
  const dark = mode === 'dark'

  // html data-theme 供 index.css 的深色覆盖规则切换（背景色斑、卡片阴影、body 底色等 CSS 层装饰）
  useEffect(() => {
    document.documentElement.dataset.theme = mode
  }, [mode])

  return (
    <ConfigProvider
      locale={zhCN}
      theme={{
        algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm,
        token: dark ? DARK_TOKEN : LIGHT_TOKEN,
        components: {
          // 卡片内边距：桌面收紧到 20px（页面密度更高），手机窄屏 16px
          Card: { ...CARD_COMPONENTS, bodyPadding: isMobile ? 16 : 20, headerPadding: isMobile ? 16 : 20 },
          // 侧边菜单 Emaily 式：选中浅色胶囊、无左侧竖条、圆角行
          Menu: {
            itemBg: 'transparent',
            ...MENU_SELECTION[mode],
            itemBorderRadius: 10,
            itemMarginInline: 10,
            itemHeight: 40,
            subMenuItemBg: 'transparent',
          },
          ...(isMobile ? MOBILE_COMPONENTS : undefined),
        },
      }}
    >
      <App />
    </ConfigProvider>
  )
}

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <Root />
  </React.StrictMode>,
)
