/** H5 我的消课记录（PRD FR-12）：时间、课时变化、教练、项目。
 *  v2.1.0（PRD V2.9）：触屏设备用 InfiniteScroll 滚动到页尾自动加载，替代「加载更多」按钮 */
import { useEffect, useState } from 'react'
import { Card, List, Skeleton, Button } from 'antd'
import { InfiniteScroll } from 'antd-mobile'
import { meApi } from '@/api/system'
import { fmtDateTime } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import type { Consumption } from '@/types'

const PAGE_SIZE = 20

export default function H5Records() {
  const [rows, setRows] = useState<Consumption[]>([])
  const [total, setTotal] = useState(0)
  const [pageNum, setPageNum] = useState(1)
  const [loading, setLoading] = useState(false)
  const [hasMore, setHasMore] = useState(true)
  // 触屏设备滚动加载（PRD V2.9）；电脑打开保留按钮加载的现有形态
  const isTouch = useIsTouchDevice()

  const loadMore = async () => {
    setLoading(true)
    try {
      const data = await meApi.consumptions(pageNum, PAGE_SIZE)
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
    void loadMore()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const list = (
    <List
      size="small"
      dataSource={rows}
      locale={{ emptyText: '暂无消课记录' }}
      renderItem={(c) => (
        <List.Item>
          <List.Item.Meta
            title={`${fmtDateTime(c.consumeTime)} ｜ ${c.project}`}
            // 不限次卡学员的记录只显示签到时间，不显示课时变化（PRD 4.7.1）
            description={
              c.unlimited
                ? (c.coachName ? `教练：${c.coachName}` : '签到')
                : `课时变化：${c.beforeCount} → ${c.afterCount}${c.lessonCount && c.lessonCount > 1 ? `（本次消 ${c.lessonCount} 节）` : ''}${c.coachName ? ` ｜ 教练：${c.coachName}` : ''}`
            }
          />
        </List.Item>
      )}
    />
  )

  return (
    <div style={{ padding: 16 }}>
      <Card title={`我的消课记录（${total} 条）`} styles={{ body: { paddingTop: 8 } }}>
        <Skeleton loading={loading && rows.length === 0} active>
          {isTouch ? (
            <>
              {list}
              {/* hasMore 为 false 时 InfiniteScroll 自动不渲染加载指示 */}
              <InfiniteScroll loadMore={loadMore} hasMore={hasMore} />
            </>
          ) : (
            <>
              {list}
              {hasMore && (
                <Button block style={{ marginTop: 8 }} loading={loading} onClick={loadMore}>
                  加载更多
                </Button>
              )}
            </>
          )}
        </Skeleton>
      </Card>
    </div>
  )
}
