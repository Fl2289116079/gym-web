/** H5 首页（PRD FR-12 / 4.11）：剩余课时大数字 + 到期时间 + 三档预警提示 + 我的积分。
 *  v1.2.0：不限次卡学员课时处显示「半年卡不限次」；去掉扫码签到说明。
 *  v1.3.0：移除「积分记录 ›」与「查看消课记录」按钮（统一通过顶部导航栏切换）。
 *  v1.4.0：下方新增「课程内容」——今天起 7 天内的排课（几点到几点、课程类型、所属教练、本次课程奖励积分） */
import { useEffect, useMemo, useRef, useState } from 'react'
import { Alert, Button, Card, Result, Skeleton, Tag, Typography } from 'antd'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import { meApi } from '@/api/system'
import { fmtDate } from '@/utils/format'
import { POINT_COLOR } from '@/utils/constants'
import type { MeCourse, MeProfile } from '@/types'

const { Text } = Typography
const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

/** 课程日期的标题：今天 / 明天，其余带星期 */
function courseDateLabel(date: string, today: string, tomorrow: string): string {
  if (date === today) return `今天 ${date.slice(5).replace('-', '月')}日`
  if (date === tomorrow) return `明天 ${date.slice(5).replace('-', '月')}日`
  const d = dayjs(date)
  return `${d.format('M月D日')} ${WEEKDAYS[d.day()]}`
}

export default function H5Home() {
  const [profile, setProfile] = useState<MeProfile | null>(null)
  const [courses, setCourses] = useState<MeCourse[]>([])
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const profileRef = useRef<MeProfile | null>(null)
  const today = dayjs().format('YYYY-MM-DD')
  const tomorrow = dayjs().add(1, 'day').format('YYYY-MM-DD')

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
    // 课程内容独立加载：排课接口失败不影响首页其余部分
    meApi.schedule().then(setCourses).catch(() => undefined)
  }

  // 按日期分组（接口已按日期、开始时间排好）
  const courseGroups = useMemo(() => {
    const groups: { date: string; items: MeCourse[] }[] = []
    courses.forEach((c) => {
      const last = groups[groups.length - 1]
      if (last && last.date === c.date) last.items.push(c)
      else groups.push({ date: c.date, items: [c] })
    })
    return groups
  }, [courses])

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

      {/* 我的积分（PRD FR-15）：只展示余额，v1.3.0 移除「积分记录 ›」入口（顶部导航已有「积分」） */}
      <Card size="small" style={{ marginTop: 16 }} title="我的积分">
        <span style={{ fontSize: 32, fontWeight: 700, color: POINT_COLOR, lineHeight: 1 }}>
          {profile ? profile.pointCount : '—'}
        </span>
      </Card>

      {/* 课程内容（v1.4.0）：今天起 7 天内的排课 */}
      <Card
        size="small"
        style={{ marginTop: 16 }}
        title={`课程内容${courses.length > 0 ? `（${courses.length} 节）` : ''}`}
      >
        {courseGroups.length === 0 ? (
          <Text type="secondary">近 7 天没有排课，请联系教练或前台排课</Text>
        ) : (
          courseGroups.map((g) => (
            <div key={g.date} style={{ marginBottom: 12 }}>
              <Text strong>{courseDateLabel(g.date, today, tomorrow)}</Text>
              {g.items.map((c) => (
                <div
                  key={c.scheduleId}
                  style={{ marginTop: 6, padding: '8px 10px', background: '#FAFAFA', borderRadius: 6 }}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                    <Text strong>{c.startTime}{c.endTime ? `–${c.endTime}` : ''}</Text>
                    <Tag color="blue" style={{ marginRight: 0 }}>{c.project}</Tag>
                  </div>
                  <Text type="secondary" style={{ display: 'block', fontSize: 13 }}>
                    所属教练：{c.coachName ?? '-'}
                  </Text>
                  <Text style={{ fontSize: 13 }}>
                    本次课程奖励：
                    {c.reward > 0 ? (
                      <Text strong style={{ color: POINT_COLOR }}>{c.reward} 积分</Text>
                    ) : (
                      <Text type="secondary">当前未开启上课积分</Text>
                    )}
                    {/* 上课积分每个自然日发一次：今天的课已签到领过就标出来，其余到店签到后发放 */}
                    {c.reward > 0 && (c.date === today ? (
                      c.rewardedToday ? <Text type="secondary">（今日已领取）</Text> : <Text type="secondary">（今天签到后发放）</Text>
                    ) : (
                      <Text type="secondary">（当天签到后发放）</Text>
                    ))}
                  </Text>
                </div>
              ))}
            </div>
          ))
        )}
      </Card>

      <div style={{ marginTop: 16, display: 'flex', gap: 12 }}>
        <Button icon={<ReloadOutlined />} onClick={() => load()}>刷新</Button>
      </div>
    </div>
  )
}
