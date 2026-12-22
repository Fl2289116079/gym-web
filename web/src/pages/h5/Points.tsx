/** H5 我的积分（PRD FR-15 / 4.11）：余额 + 积分记录（时间、增减、操作类型、操作人） */
import { useEffect, useState } from 'react'
import { Button, Card, Flex, List, Skeleton, Tag, Typography } from 'antd'
import { InfiniteScroll } from 'antd-mobile'
import { meApi } from '@/api/system'
import { fmtDateTime, fmtDelta } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import { POINT_COLOR } from '@/utils/constants'
import { POINT_TYPE_LABEL } from '@/types'
import type { MeProfile, PointLog } from '@/types'

const { Text } = Typography
const PAGE_SIZE = 20

export default function H5Points() {
  const [profile, setProfile] = useState<MeProfile | null>(null)
  const [rows, setRows] = useState<PointLog[]>([])
  const [total, setTotal] = useState(0)
  const [pageNum, setPageNum] = useState(1)
  const [loading, setLoading] = useState(false)
  const [hasMore, setHasMore] = useState(true)
  // 触屏设备滚动加载（PRD V2.9）；电脑打开保留按钮加载的现有形态
  const isTouch = useIsTouchDevice()

  const loadMore = async () => {
    setLoading(true)
    try {
      const data = await meApi.pointLogs(pageNum, PAGE_SIZE)
      setRows((prev) => (pageNum === 1 ? data.list : [...prev, ...data.list]))
      setTotal(data.total)
      setHasMore(pageNum * PAGE_SIZE < data.total)
      setPageNum((p) => p + 1)
    } catch {
      setHasMore(false)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    meApi.profile().then(setProfile).catch(() => undefined)
    void loadMore()
  }, [])

  return (
    <div style={{ padding: 16 }}>
      <Card>
        <div style={{ textAlign: 'center' }}>
          <div style={{ fontSize: 48, fontWeight: 700, color: POINT_COLOR, lineHeight: 1.1 }}>
            {profile ? profile.pointCount : '—'}
          </div>
          <Text type="secondary" style={{ fontSize: 13 }}>我的积分</Text>
        </div>
      </Card>

      <Card title={`积分记录（${total} 条）`} style={{ marginTop: 16 }} styles={{ body: { paddingTop: 8 } }}>
        <Skeleton loading={loading && rows.length === 0} active>
          <List
            size="small"
            dataSource={rows}
            locale={{ emptyText: '暂无积分记录' }}
            renderItem={(l) => (
              <List.Item>
                <Flex align="center" justify="space-between" gap={12} style={{ width: '100%' }}>
                  <List.Item.Meta
                    title={
                      <>
                        <Tag color={l.type === 'DAILY_REWARD' ? 'gold' : 'blue'} style={{ marginRight: 6 }}>
                          {POINT_TYPE_LABEL[l.type] ?? l.type}
                        </Tag>
                        <Text style={{ fontSize: 13 }}>{fmtDateTime(l.createdAt)}</Text>
                      </>
                    }
                    description={`操作人：${l.operatorName || '系统'}${l.remark ? ` ｜ ${l.remark}` : ''} ｜ 变动后 ${l.afterCount} 分`}
                  />
                  <Text
                    strong
                    type={l.delta < 0 ? 'danger' : undefined}
                    style={{ fontSize: 18, whiteSpace: 'nowrap', color: l.delta < 0 ? undefined : POINT_COLOR }}
                  >
                    {fmtDelta(l.delta)}
                  </Text>
                </Flex>
              </List.Item>
            )}
          />
        </Skeleton>
        {isTouch ? (
          <InfiniteScroll loadMore={loadMore} hasMore={hasMore} />
        ) : (
          hasMore && (
            <Button block style={{ marginTop: 8 }} loading={loading} onClick={loadMore}>
              加载更多
            </Button>
          )
        )}
      </Card>
    </div>
  )
}
