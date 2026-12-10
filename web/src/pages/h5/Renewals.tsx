/** H5 我的续费/充值记录（PRD FR-12）：金额、课时、新到期时间。
 *  不限次卡学员的续费只延长有效期，不显示课时（v1.2.0） */
import { useEffect, useState } from 'react'
import { Card, List, Skeleton, Typography } from 'antd'
import { meApi } from '@/api/system'
import { fmtDate, fmtDateTime, fmtMoney } from '@/utils/format'
import type { MeProfile, Renewal } from '@/types'

const { Text } = Typography

export default function H5Renewals() {
  const [rows, setRows] = useState<Renewal[]>([])
  const [loading, setLoading] = useState(true)
  const [unlimited, setUnlimited] = useState(false)

  useEffect(() => {
    meApi
      .renewals()
      .then(setRows)
      .catch(() => undefined)
      .finally(() => setLoading(false))
    meApi.profile().then((p: MeProfile) => setUnlimited(p.unlimited)).catch(() => undefined)
  }, [])

  // 金额字段后端按 DECIMAL 序列化成字符串（如 "4880.00"），直接相加会拼成 "04880.00"
  const totalPrice = rows.reduce((s, r) => s + Number(r.price ?? 0), 0)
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
                  title={
                    unlimited
                      ? `${fmtDateTime(r.renewTime)} ｜ ${fmtMoney(r.price)} ｜ 有效期延长`
                      : `${fmtDateTime(r.renewTime)} ｜ ${fmtMoney(r.price)} ｜ +${r.lessonCount} 课时`
                  }
                  description={`新到期时间：${r.expireDate ? fmtDate(r.expireDate) : '不变'}${r.remark ? ` ｜ ${r.remark}` : ''}`}
                />
              </List.Item>
            )}
          />
          {rows.length > 0 && (
            <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
              累计 {fmtMoney(totalPrice)}{unlimited ? '' : ` ｜ 累计 +${totalLessons} 课时`}
            </Text>
          )}
        </Skeleton>
      </Card>
    </div>
  )
}
