/** 站内通知（v1.5.0）：顶栏的通知铃铛，管理端与学员端共用。
 *  教练收到：学员请假、新约课、候补补进、有学员没能自动签到；学员收到：候补成功、自动签到结果。
 *  每 60 秒查一次未读数；点开看列表并全部标为已读，点某条跳到对应页面 */
import { useCallback, useEffect, useState } from 'react'
import { Badge, Button, Drawer, Empty, List, Space, Tag, Typography, theme as antdTheme } from 'antd'
import { BellOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { notificationApi } from '@/api/system'
import { fmtDateTime } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import { NOTIFICATION_TYPE_LABEL, type Notification, type NotificationType } from '@/types'

const { Text } = Typography

const POLL_MS = 60_000
/** 抽屉里一次列出的条数 */
const PAGE_SIZE = 50

const TYPE_COLOR: Record<NotificationType, string> = {
  LEAVE: 'orange',
  BOOKING: 'blue',
  BOOKING_CANCEL: 'default',
  WAITLIST_OK: 'green',
  AUTO_SIGNED: 'green',
  AUTO_SIGN_FAILED: 'red',
}

/** 未读数：挂载时查一次，之后每分钟查一次（页面在后台时不查） */
function useUnreadCount() {
  const [unread, setUnread] = useState(0)
  const refresh = useCallback(() => {
    notificationApi.unreadCount().then(setUnread).catch(() => undefined)
  }, [])
  useEffect(() => {
    refresh()
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') refresh()
    }, POLL_MS)
    return () => clearInterval(timer)
  }, [refresh])
  return { unread, refresh }
}

export default function NotificationBell({ size }: { size?: 'small' | 'middle' }) {
  const { token } = antdTheme.useToken()
  const navigate = useNavigate()
  // 触屏设备抽屉全宽（PRD V2.9）：380px 固定宽超过手机屏宽，边缘会被裁掉
  const isTouch = useIsTouchDevice()
  const { unread, refresh } = useUnreadCount()
  const [open, setOpen] = useState(false)
  const [rows, setRows] = useState<Notification[]>([])
  const [loading, setLoading] = useState(false)

  const openDrawer = async () => {
    setOpen(true)
    setLoading(true)
    try {
      // 先取列表再标已读：列表里还要显示哪几条是新的
      setRows((await notificationApi.page(1, PAGE_SIZE)).list)
      if (unread > 0) await notificationApi.markAllRead()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
      refresh()
    }
  }

  const go = (n: Notification) => {
    setOpen(false)
    if (n.link) navigate(n.link)
  }

  return (
    <>
      <Button
        type="text"
        size={size}
        aria-label="通知"
        title="通知"
        icon={(
          <Badge count={unread} size="small" offset={[2, -2]}>
            <BellOutlined style={{ fontSize: 16 }} />
          </Badge>
        )}
        onClick={openDrawer}
      />
      <Drawer
        open={open}
        title={`通知${unread > 0 ? `（${unread} 条未读）` : ''}`}
        onClose={() => setOpen(false)}
        width={isTouch ? '100%' : 380}
        destroyOnClose
      >
        <List
          size="small"
          loading={loading}
          dataSource={rows}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无通知" /> }}
          renderItem={(n) => (
            <List.Item
              style={{ cursor: n.link ? 'pointer' : undefined, background: n.read ? undefined : token.colorPrimaryBg, paddingInline: 8 }}
              onClick={() => go(n)}
            >
              <List.Item.Meta
                title={(
                  <Space size={4} wrap>
                    {!n.read && <Tag color="blue" style={{ marginRight: 0 }}>新</Tag>}
                    <Text strong={!n.read}>{n.title}</Text>
                    <Tag color={TYPE_COLOR[n.type]} style={{ marginRight: 0 }}>{NOTIFICATION_TYPE_LABEL[n.type]}</Tag>
                  </Space>
                )}
                description={(
                  <>
                    <div>{n.content}</div>
                    <Text type="secondary" style={{ fontSize: 12 }}>{fmtDateTime(n.createdAt)}{n.link ? ' · 点击查看' : ''}</Text>
                  </>
                )}
              />
            </List.Item>
          )}
        />
      </Drawer>
    </>
  )
}
