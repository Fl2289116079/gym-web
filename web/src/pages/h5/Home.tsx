/** H5 首页（PRD FR-12 / 4.11）：剩余课时大数字 + 到期时间 + 三档预警提示 + 我的积分。
 *  v1.2.0：不限次卡学员课时处显示「半年卡不限次」；去掉扫码签到说明。
 *  v1.3.0：移除「积分记录 ›」与「查看消课记录」按钮（统一通过顶部导航栏切换）。
 *  v1.5.0：「课程内容」重做——上课时间前面带周几；选了班的学员下课后由系统自动签到，不用再手动签到；
 *  请假后这节课不扣课时；约的课可以取消。约课 / 调课从「约课」页进
 *  v1.7.0：临时约的课在这里用「请假」取消（约课处不再显示自己的固定班级）
 *  v1.10.0：当天的课当天内都可以请假（能否请由后端按课次是否已处理判定）；请假提示同步给馆长 */
import { useEffect, useMemo, useRef, useState } from 'react'
import { Alert, Button, Card, Form, Input, Modal, Popconfirm, Result, Skeleton, Tag, Typography, message, theme as antdTheme } from 'antd'
import { CalendarOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import { useNavigate } from 'react-router-dom'
import { PullToRefresh } from 'antd-mobile'
import { meApi } from '@/api/system'
import { fmtDate } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import { POINT_COLOR } from '@/utils/constants'
import { WEEKDAY_NAMES, type MeCourse, type MeProfile } from '@/types'

const { Text } = Typography

/** 课程日期的标题：今天 / 明天，其余只写日期（每节课前面已带周几） */
function courseDateLabel(date: string, today: string, tomorrow: string): string {
  if (date === today) return `今天 ${date.slice(5).replace('-', '月')}日`
  if (date === tomorrow) return `明天 ${date.slice(5).replace('-', '月')}日`
  return `${date.slice(5).replace('-', '月')}日`
}

/** 这一节课的类型与状态标签 */
function CourseTags({ c }: { c: MeCourse }) {
  if (c.type === 'WAITLIST') return <Tag color="gold" style={{ marginRight: 0 }}>候补中</Tag>
  return (
    <>
      {c.type === 'BOOKING' && <Tag color="blue" style={{ marginRight: c.status === 'WAITING' ? 0 : undefined }}>约课</Tag>}
      {c.status === 'SIGNED' && <Tag color="green" style={{ marginRight: 0 }}>已签到</Tag>}
      {c.status === 'LEAVE' && <Tag color="orange" style={{ marginRight: 0 }}>已请假</Tag>}
      {c.status === 'SKIPPED' && <Tag color="red" style={{ marginRight: 0 }}>未签到</Tag>}
    </>
  )
}

export default function H5Home() {
  const { token } = antdTheme.useToken()
  // 触屏设备：下拉刷新替代顶部的「刷新」按钮（PRD V2.9 4.11），App 式手势
  const isTouch = useIsTouchDevice()
  const [profile, setProfile] = useState<MeProfile | null>(null)
  const [courses, setCourses] = useState<MeCourse[]>([])
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const navigate = useNavigate()
  const [leaveFor, setLeaveFor] = useState<MeCourse | null>(null)
  const [leaving, setLeaving] = useState(false)
  const [leaveForm] = Form.useForm<{ reason: string }>()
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

  /** 请假：这节课不自动签到、不扣课时；当天的课当天内都可以请 */
  const submitLeave = async ({ reason }: { reason?: string }) => {
    if (!leaveFor) return
    setLeaving(true)
    try {
      await meApi.leave({ classId: leaveFor.classId, date: leaveFor.date, reason: reason?.trim() || undefined })
      message.success('已请假，这节课不扣课时')
      setLeaveFor(null)
      load(true)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLeaving(false)
    }
  }

  const cancelBooking = async (c: MeCourse) => {
    try {
      await meApi.cancelBooking(c.bookingId!)
      message.success(c.type === 'WAITLIST' ? '已取消候补' : '已请假，这节临时约的课已取消')
      load(true)
    } catch {
      /* 拦截器已提示 */
    }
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
    <PullToRefresh
      onRefresh={isTouch ? async () => { load() } : undefined}
    >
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
                    <div style={{ fontSize: 34, fontWeight: 700, color: '#4F6BED', lineHeight: 1.2, padding: '10px 0' }}>
                      半年卡不限次
                    </div>
                  ) : (
                    <>
                      <div style={{ fontSize: 56, fontWeight: 700, color: '#4F6BED', lineHeight: 1 }}>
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

        {/* 课程内容（v1.5.0）：今天起 7 天内的课，下课后系统自动签到 */}
        <Card
          size="small"
          style={{ marginTop: 16 }}
          title={`课程内容${courses.length > 0 ? `（${courses.length} 节）` : ''}`}
          extra={(
            <Button size="small" type="link" icon={<CalendarOutlined />} style={{ padding: 0 }} onClick={() => navigate('/h5/booking')}>
              约课 / 调课
            </Button>
          )}
        >
          {/* 不限次卡不扣课时，「自动签到并扣课时」这句对它不适用，不显示（v6.0 需求文档） */}
          {!profile?.unlimited && (
            <Text type="secondary" style={{ display: 'block', fontSize: 12, marginBottom: 8 }}>
              课程结束后系统自动签到并扣课时；有事来不了，当天的课在当天内都可以请假，请假不扣课时。
            </Text>
          )}
          {courseGroups.length === 0 ? (
            <Text type="secondary">近 7 天没有课程，请联系教练或前台选班</Text>
          ) : (
            courseGroups.map((g) => (
              <div key={g.date} style={{ marginBottom: 12 }}>
                <Text strong>{courseDateLabel(g.date, today, tomorrow)}</Text>
                {g.items.map((c) => (
                  <div
                    key={`${c.classId}-${c.date}`}
                    style={{ marginTop: 6, padding: '8px 10px', background: token.colorFillQuaternary, borderRadius: 6 }}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                      {/* 上课时间前面带周几（V5.0 需求文档） */}
                      <Text strong>{WEEKDAY_NAMES[c.weekday]} {c.startTime}–{c.endTime}</Text>
                      <Tag color="blue">{c.project}</Tag>
                      <CourseTags c={c} />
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
                      {/* 上课积分每个自然日发一次：今天的课已签到领过就标出来，其余课后自动签到时发放 */}
                      {c.reward > 0 && (c.date === today ? (
                        c.rewardedToday ? <Text type="secondary">（今日已领取）</Text> : <Text type="secondary">（下课后自动签到时发放）</Text>
                      ) : (
                        <Text type="secondary">（当天课后自动签到时发放）</Text>
                      ))}
                    </Text>
                    {(c.canLeave || c.canCancelBooking) && (
                      /* 触屏设备按钮放大到易点尺寸（v2.1.0，PRD V2.9） */
                      <div style={{ marginTop: 6, display: 'flex', gap: 8 }}>
                        {c.canLeave && <Button size={isTouch ? 'middle' : 'small'} danger onClick={() => { leaveForm.resetFields(); setLeaveFor(c) }}>请假</Button>}
                        {/* 临时约的课在这里请假=取消这次约课（v7.0 需求文档）；候补中的还是「取消候补」 */}
                        {c.canCancelBooking && (
                          <Popconfirm
                            title={c.type === 'WAITLIST' ? '取消候补这一节课？' : '请假将取消这节临时约的课？'}
                            okText="确认"
                            onConfirm={() => cancelBooking(c)}
                          >
                            <Button size={isTouch ? 'middle' : 'small'}>{c.type === 'WAITLIST' ? '取消候补' : '请假'}</Button>
                          </Popconfirm>
                        )}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            ))
          )}
        </Card>

        <Modal
          open={leaveFor !== null}
          title="请假"
          onCancel={() => setLeaveFor(null)}
          onOk={() => leaveForm.submit()}
          confirmLoading={leaving}
          okText="确认请假"
          destroyOnClose
        >
          {leaveFor && (
            <>
              <Text strong style={{ display: 'block', marginBottom: 8 }}>
                {courseDateLabel(leaveFor.date, today, tomorrow)} {WEEKDAY_NAMES[leaveFor.weekday]} {leaveFor.startTime}–{leaveFor.endTime}　{leaveFor.project}
              </Text>
              <Text type="secondary" style={{ display: 'block', marginBottom: 8 }}>请假后这节课不自动签到、不扣课时，教练和馆长会收到通知</Text>
              <Form form={leaveForm} layout="vertical" onFinish={submitLeave}>
                <Form.Item name="reason" label="请假原因">
                  <Input maxLength={100} placeholder="选填" />
                </Form.Item>
              </Form>
            </>
          )}
        </Modal>

        <div style={{ marginTop: 16, display: 'flex', gap: 12 }}>
          <Button icon={<ReloadOutlined />} onClick={() => load()}>刷新</Button>
        </div>
      </div>
    </PullToRefresh>
  )
}
