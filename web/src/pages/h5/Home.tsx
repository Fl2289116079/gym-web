/** H5 首页（PRD FR-12 / 4.11）：剩余课时大数字 + 到期时间 + 三档预警提示 + 我的积分。
 *  v1.2.0：不限次卡学员课时处显示「半年卡不限次」；去掉扫码签到说明 */
import { useEffect, useRef, useState } from 'react'
import { Alert, Button, Card, Result, Skeleton, Typography } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { meApi } from '@/api/system'
import { fmtDate } from '@/utils/format'
import type { MeProfile } from '@/types'

const { Text } = Typography

export default function H5Home() {
  const [profile, setProfile] = useState<MeProfile | null>(null)
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const navigate = useNavigate()
  const profileRef = useRef<MeProfile | null>(null)

  const load = (silent = false) => {
    setLoading(!silent)
    meApi
      .profile()
      .then((p) => {
        profileRef.current = p
        setProfile(p)
        setFailed(false)
      })
      .catch(() => {
        // 首次失败标记；后续轮询失败静默（避免错误提示堆叠）
        setFailed(profileRef.current === null)
      })
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
    // 每 60 秒刷新剩余课时（课时余额实时更新，PRD 4.7.3）；仅成功后进入轮询
    const timer = setInterval(() => {
      if (profileRef.current !== null) {
        meApi.profile().then(setProfile).catch(() => undefined)
      }
    }, 60_000)
    return () => clearInterval(timer)
  }, [])

  if (failed && !loading) {
    return (
      <div style={{ padding: 16, paddingTop: 40 }}>
        <Result
          status="warning"
          title="数据加载失败"
          subTitle="请检查网络后重试"
          extra={<Button type="primary" icon={<ReloadOutlined />} onClick={() => load()}>重新加载</Button>}
        />
      </div>
    )
  }

  return (
    <div style={{ padding: 16, paddingTop: 16 }}>
      <Card>
        <Skeleton loading={loading} active paragraph={{ rows: 4 }}>
          {profile && (
            <>
              <Text type="secondary" style={{ fontSize: 13 }}>
                {profile.name} ｜ {profile.project}
              </Text>
              <div style={{ textAlign: 'center', margin: '16px 0' }}>
                {profile.unlimited ? (
                  // 不限次卡（半年卡）没有课时数字，课时处直接显示卡类型
                  <div style={{ fontSize: 34, fontWeight: 700, color: '#0066D6', lineHeight: 1.2, padding: '10px 0' }}>
                    半年卡不限次
                  </div>
                ) : (
                  <>
                    <div style={{ fontSize: 56, fontWeight: 700, color: '#0066D6', lineHeight: 1 }}>
                      {profile.lessonCount}
                    </div>
                    <Text type="secondary" style={{ fontSize: 13 }}>剩余课时</Text>
                  </>
                )}
              </div>
              <div style={{ textAlign: 'center', marginBottom: 8 }}>
                <Text>有效期至 {fmtDate(profile.expireDate)}</Text>
              </div>
              {profile.expired && <Alert type="error" message="课时已到期，请联系前台续费" />}
              {profile.expired === false && profile.nearExpire && (
                <Alert type="warning" message="即将到期，请联系前台续费" />
              )}
              {/* 不限次卡没有课时余额，不提示课时不足 */}
              {!profile.unlimited && profile.lessonCount > 0 && profile.lowLesson && (
                <Alert type="warning" message={`课时仅剩 ${profile.lessonCount} 节，建议尽快续费`} />
              )}
              {!profile.unlimited && profile.lessonCount === 0 && (
                <Alert type="error" message="剩余课时为 0，请联系前台续费" />
              )}
            </>
          )}
        </Skeleton>
      </Card>

      {/* 我的积分（PRD FR-15）：余额 + 进入积分记录；profile 未加载时显示占位 */}
      <Card
        size="small"
        style={{ marginTop: 16 }}
        title="我的积分"
        extra={<Text type="secondary" style={{ fontSize: 12 }}>积分记录 ›</Text>}
        onClick={() => navigate('/h5/points')}
        styles={{ body: { cursor: 'pointer' } }}
      >
        {/* 学员端不再展示「每天首次签到消课 +300 积分」的说明（v2.0 需求：移除） */}
        <span style={{ fontSize: 32, fontWeight: 700, color: '#D48806', lineHeight: 1 }}>
          {profile ? profile.pointCount : '—'}
        </span>
      </Card>

      <div style={{ marginTop: 16, display: 'flex', gap: 12 }}>
        <Button icon={<ReloadOutlined />} onClick={() => load()}>刷新</Button>
        <Button type="primary" onClick={() => navigate('/h5/records')}>查看消课记录</Button>
      </div>
    </div>
  )
}
