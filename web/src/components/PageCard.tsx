/** 列表页卡片（PRD NFR-09 手机浏览器可用）：工具栏宽屏放标题右侧，手机窄屏换到标题下方并自动折行。
 *  antd Card 头部不折行，窄屏下工具栏留在标题右侧会溢出卡片 */
import type { ReactNode } from 'react'
import { Card, Flex } from 'antd'
import type { CardProps } from 'antd'
import { useIsMobile } from '@/utils/responsive'

type Props = CardProps & { tools: ReactNode }

export default function PageCard({ title, tools, styles, children, ...rest }: Props) {
  const isMobile = useIsMobile()
  const toolbar = (
    <Flex
      wrap
      gap={8}
      align="center"
      style={isMobile ? { margin: '12px 0' } : { justifyContent: 'flex-end' }}
    >
      {tools}
    </Flex>
  )

  return (
    <Card
      {...rest}
      // 宽屏：标题不参与收缩，中等宽度放不下时由工具栏折行，标题不被截断；
      // 窄屏：标题保持可收缩（默认 flex: 1），工具栏才会在标题宽度内折行
      styles={{ ...styles, ...(isMobile ? {} : { title: { flex: 'none' } }) }}
      title={isMobile ? <>{title}{toolbar}</> : title}
      extra={isMobile ? undefined : toolbar}
    >
      {children}
    </Card>
  )
}
