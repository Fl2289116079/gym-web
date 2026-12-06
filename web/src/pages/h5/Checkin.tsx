/** H5 扫码签到确认页（PRD FR-08 / 4.7.2 规则 3）：显示姓名与剩余课时 → 确认签到（幂等） */
import { useState } from 'react'
import { Alert, Button, Card, Result, Skeleton, Typography } from 'antd'
import { useParams } from 'react-router-dom'
import { sessionApi } from '@/api/system'

const { Text } = Typography

export default function H5Checkin() {
  const { token } = useParams<{ token: string }>()
  const [status, setStatus] = useState<'idle' | 'done' | 'dup' | 'fail'>('idle')
  const [result, setResult] = useState<{ studentName: string; afterCount: number } | null>(null)
  const [loading, setLoading] = useState(false)

  const doCheckin = async () => {
    if (!token) return
    setLoading(true)
    try {
      // 签到即消课：校验会话有效、课时>0、未重复签到 → 扣 1 课时（PRD 4.7.2）
      const data = await sessionApi.checkin(token)
      setResult(data)
      setStatus('done')
    } catch (e) {
      // 幂等：重复签到返回「已签到」（PRD 6.5.2）
      const msg = e instanceof Error ? e.message : ''
      if (msg.includes('已签到')) {
        setStatus('dup')
      } else {
        setStatus('fail')
      }
    } finally {
      setLoading(false)
    }
  }

  return (
    <div style={{ padding: 16, paddingTop: 40 }}>
      <Card>
        <Skeleton loading={false} active={false}>
          <div style={{ textAlign: 'center', marginBottom: 24 }}>
            <div style={{ fontSize: 18, fontWeight: 700 }}>课堂签到</div>
            <Text type="secondary" style={{ fontSize: 12 }}>
              点击确认签到将自动扣减 1 课时
            </Text>
          </div>

          {status === 'idle' && (
            <Button
              type="primary"
              size="large"
              block
              loading={loading}
              onClick={doCheckin}
              style={{ height: 48, fontSize: 16, fontWeight: 600 }}
            >
              确认签到
            </Button>
          )}

          {status === 'done' && result && (
            <Result
              status="success"
              title={`${result.studentName} 签到成功`}
              subTitle={`剩余课时：${result.afterCount}`}
            />
          )}

          {status === 'dup' && (
            <Result status="info" title="您本节课已签到" subTitle="请勿重复签到，如有疑问请联系教练" />
          )}

          {status === 'fail' && (
            <Alert
              type="error"
              message="签到失败"
              description="可能原因：剩余课时不足请联系前台续费、二维码已过期，或会话已结束（PRD 4.7.2）"
            />
          )}
        </Skeleton>
      </Card>
    </div>
  )
}
