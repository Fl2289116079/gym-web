/** H5 我的续费/充值记录（PRD FR-12）：金额、课时、新到期时间 */
import { useEffect, useState } from 'react'
import { Card, List, Skeleton, Typography } from 'antd'
import { meApi } from '@/api/system'
import { fmtDate, fmtDateTime, fmtMoney } from '@/utils/format'
import type { Renewal } from '@/types'

const { Text } = Typography

export default function H5Renewals() {
  const [rows, setRows] = useState<Renewal[]>([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    meApi
      .renewals()
      .then(setRows)
      .catch(() => undefined)
      .finally(() => setLoading(false))
  }, [])

  const totalPrice = rows.reduce((s, r) => s + r.price, 0)
  const totalLessons = rows.reduce((s, r) => s + r.lessonCount, 0)

  return (
    <div style={{ padding: 16 }}>
      <Card title={`我的续费记录（${rows.length} 次）`} styles={{ body: { paddingTop: 8 } }}>
        <Skeleton loading={loading && rows.length === 0} active>
          <List
            size="small"
            dataSource={rows}
            locale={{ emptyText: '暂无续费记录' }}
            renderItem={(r) => (
              <List.Item>
                <List.Item.Meta
                  title={`${fmtDateTime(r.renewTime)} ｜ ${fmtMoney(r.price)} ｜ +${r.lessonCount} 课时`}
                  description={`新到期时间：${r.expireDate ? fmtDate(r.expireDate) : '不变'}${r.remark ? ` ｜ ${r.remark}` : ''}`}
                />
              </List.Item>
            )}
          />
          {rows.length > 0 && (
            <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
              累计 {fmtMoney(totalPrice)} ｜ 累计 +{totalLessons} 课时
            </Text>
          )}
        </Skeleton>
      </Card>
    </div>
  )
}
