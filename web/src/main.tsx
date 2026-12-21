import React from 'react'
import ReactDOM from 'react-dom/client'
import { ConfigProvider } from 'antd'
import type { ThemeConfig } from 'antd'
import zhCN from 'antd/locale/zh_CN'
import dayjs from 'dayjs'
import 'dayjs/locale/zh-cn'
import App from './App'
import { useIsMobile } from '@/utils/responsive'
import './index.css'

dayjs.locale('zh-cn')

/** v2.0.0 视觉升级：Emaily 式柔和浅色 SaaS 风——蓝紫主色、微灰蓝底、大圆角、分层软阴影。
 *  业务规则与数据口径不变，只动主题层（PRD 5.1 界面视觉风格节） */
const theme: ThemeConfig['token'] = {
  colorPrimary: '#4F6BED',
  colorBgLayout: '#F6F7FB',
  colorText: '#26262E',
  colorTextSecondary: '#8A8FA3',
  colorBorderSecondary: '#EFF0F6',
  borderRadius: 10,
  // 弹层（下拉/浮层）用更柔和的投影，替代 antd 默认偏硬的阴影
  boxShadowSecondary: '0 4px 16px rgba(38, 46, 82, 0.10)',
}

/** 手机窄屏（PRD NFR-09）：表格行更紧凑，一屏多显示几行；指标数字略小，工作台半宽卡片里放得下金额 */
const MOBILE_COMPONENTS: ThemeConfig['components'] = {
  Table: { cellPaddingBlockMD: 8, cellPaddingInlineMD: 8 },
  Statistic: { contentFontSize: 20 },
}

/** 卡片组件 token 单独提成常量：Root 里要按端合并内边距，直接从 components 索引会拿到可空类型 */
const CARD_COMPONENTS: NonNullable<ThemeConfig['components']>['Card'] = { borderRadiusLG: 14 }

/** 全端组件级调整：卡片 14px 大圆角；侧边菜单从「灰字列表」改成 Emaily 式——
 *  选中浅色胶囊、无左侧竖条、圆角行 */
const BASE_COMPONENTS: ThemeConfig['components'] = {
  Card: CARD_COMPONENTS,
  Menu: {
    itemBg: 'transparent',
    itemSelectedBg: '#EAEFFE',
    itemSelectedColor: '#4F6BED',
    itemBorderRadius: 10,
    itemMarginInline: 10,
    itemHeight: 40,
    subMenuItemBg: 'transparent',
  },
}

function Root() {
  const isMobile = useIsMobile()
  return (
    <ConfigProvider
      locale={zhCN}
      theme={{
        token: theme,
        components: {
          ...BASE_COMPONENTS,
          // 卡片内边距：桌面收紧到 20px（页面密度更高），手机窄屏 16px。
          // Card 必须在这里合并——components 里同名键是整键覆盖，靠下面的展开兜不住
          Card: { ...CARD_COMPONENTS, bodyPadding: isMobile ? 16 : 20, headerPadding: isMobile ? 16 : 20 },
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
