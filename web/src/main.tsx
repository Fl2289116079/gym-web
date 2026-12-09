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

const theme: ThemeConfig['token'] = {
  // 对齐单机版视觉（PRD 4.3 与旧版 main_window.qss 色系）
  colorPrimary: '#0066D6',
  colorBgLayout: '#F5F5F7',
  colorText: '#1D1D1F',
  colorTextSecondary: '#86868B',
  borderRadius: 8,
}

/** 手机窄屏（PRD NFR-09）：卡片标题栏与正文内边距收到 16px、表格行更紧凑，一屏多显示几行；
 *  指标数字略小，工作台半宽卡片里放得下金额 */
const MOBILE_COMPONENTS: ThemeConfig['components'] = {
  Card: { bodyPadding: 16, headerPadding: 16 },
  Table: { cellPaddingBlockMD: 8, cellPaddingInlineMD: 8 },
  Statistic: { contentFontSize: 20 },
}

function Root() {
  const isMobile = useIsMobile()
  return (
    <ConfigProvider
      locale={zhCN}
      theme={{ token: theme, components: isMobile ? MOBILE_COMPONENTS : undefined }}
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
