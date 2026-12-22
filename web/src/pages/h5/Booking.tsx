/** 学员端约课（v1.5.0，V5.0 需求文档）：最长提前一周，在课表里选其它班级的课。
 *  约课只改当次课程，原先的固定上课时间不变（要长期换课由教练 / 馆长在学员编辑里改）；
 *  可以顺带指定这一周调换哪一节原课，被调换的那一节不再自动签到。
 *  班级满了约不进，可以候补；有人请假自动补进并发通知。
 *  v1.7.0：自己的固定班级不再出现在约课列表（首页已显示这些课），只提供别人的班；约上的课在首页可请假取消 */
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Button, Card, Form, Input, List, Modal, Popconfirm, Radio, Space, Tag, Typography, message, theme as antdTheme } from 'antd'
import { CalendarOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import { meApi } from '@/api/system'
import { WEEKDAY_NAMES, type BookingOption } from '@/types'

const { Text, Paragraph } = Typography

/** 不调换原课程 */
const NO_SWAP = 0

/** 日期标题：今天 / 明天，其余只写日期（每节课前面已带周几） */
function dateLabel(date: string): string {
  const d = dayjs(date)
  if (d.isSame(dayjs(), 'day')) return `今天 ${date.slice(5).replace('-', '月')}日`
  if (d.isSame(dayjs().add(1, 'day'), 'day')) return `明天 ${date.slice(5).replace('-', '月')}日`
  return `${date.slice(5).replace('-', '月')}日`
}

/** 名额文案 */
function seatsText(o: BookingOption): string {
  if (o.mine) return ''
  // 后端全局 JSON 序列化忽略 null 字段（application.yml non_null），不限人数的班响应里没有 capacity 字段，
  // 这里拿到的是 undefined——必须用 == null 同时覆盖两种情况，=== null 会把不限人数的班错标成「已满」
  if (o.capacity == null) return '不限人数'
  return o.seatsLeft && o.seatsLeft > 0 ? `剩余 ${o.seatsLeft} 个名额` : '已满'
}

interface BookForm {
  fromClassId: number
  remark?: string
}

export default function H5Booking() {
  const { token } = antdTheme.useToken()
  const [options, setOptions] = useState<BookingOption[]>([])
  const [loading, setLoading] = useState(true)
  const [target, setTarget] = useState<BookingOption | null>(null)
  const [waitlist, setWaitlist] = useState(false)
  const [saving, setSaving] = useState(false)
  const [form] = Form.useForm<BookForm>()

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setOptions(await meApi.bookingOptions())
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  // 按日期分组（接口已按日期、开始时间排好）
  const groups = useMemo(() => {
    const result: { date: string; items: BookingOption[] }[] = []
    options.forEach((o) => {
      const last = result[result.length - 1]
      if (last && last.date === o.date) last.items.push(o)
      else result.push({ date: o.date, items: [o] })
    })
    return result
  }, [options])


  const openBook = (o: BookingOption, asWaitlist: boolean) => {
    setTarget(o)
    setWaitlist(asWaitlist)
    // 这一周只有一节可调换的原课时，服务端不传也会自动调换那一节
    const only = o.fromOptions && o.fromOptions.length === 1 ? o.fromOptions[0].classId : NO_SWAP
    form.resetFields()
    form.setFieldsValue({ fromClassId: only, remark: '' })
  }

  const submit = async (v: BookForm) => {
    if (!target) return
    setSaving(true)
    try {
      const result = await meApi.book({
        classId: target.classId,
        date: target.date,
        fromClassId: v.fromClassId === NO_SWAP ? undefined : v.fromClassId,
        waitlistOk: waitlist,
        remark: v.remark?.trim() || undefined,
      })
      message.success(result.message)
      setTarget(null)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const cancel = async (o: BookingOption) => {
    try {
      await meApi.cancelBooking(o.bookingId!)
      message.success('已取消')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  return (
    <div style={{ padding: 16 }}>
      <Card
        title="约课"
        extra={<Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>}
        styles={{ body: { paddingTop: 8 } }}
      >
        {/* 约课规则说明较长（v2.1.0）：默认折两行，点「展开」看全文，不占首屏 */}
        <Text type="secondary" style={{ display: 'block', fontSize: 13, marginBottom: 8 }}>
          <Paragraph
            type="secondary"
            style={{ fontSize: 13, marginBottom: 0 }}
            ellipsis={{ rows: 2, expandable: 'collapsible', symbol: '…展开' }}
          >
            最早可提前一周约课，最迟课前一小时。约课为临时更改的课程，本次课程结束后下周自动恢复为原课程时间，若需长期更改请联系教练。若约课班级已满员自动转为候补，有空位时会自动补进。自己班级的课不在这里，约课成功后可在首页「课程内容」请假取消。
          </Paragraph>
        </Text>
        <List
          size="small"
          loading={loading}
          dataSource={groups}
          locale={{ emptyText: '近 7 天没有可约的课程' }}
          renderItem={(g) => (
            <List.Item style={{ display: 'block', paddingInline: 0 }}>
              <Text strong>{dateLabel(g.date)}</Text>
              {g.items.map((o) => (
                <div
                  key={`${o.classId}-${o.date}`}
                  style={{ marginTop: 8, padding: '8px 10px', background: token.colorFillQuaternary, borderRadius: 6 }}
                >
                  <Space size={6} wrap>
                    <Text strong>{WEEKDAY_NAMES[o.weekday]} {o.startTime}–{o.endTime}</Text>
                    <Tag color="blue" style={{ marginRight: 0 }}>{o.project}</Tag>
                    {o.mine && o.bookingStatus === 'BOOKED' && <Tag color="green" style={{ marginRight: 0 }}>已约</Tag>}
                    {o.mine && o.bookingStatus === 'WAITING' && <Tag color="gold" style={{ marginRight: 0 }}>候补中</Tag>}
                  </Space>
                  <Text type="secondary" style={{ display: 'block', fontSize: 13 }}>
                    教练：{o.coachName ?? '-'}
                    {o.mine ? '' : ` ｜ ${seatsText(o)}`}
                    {o.note ? ` ｜ ${o.note}` : ''}
                  </Text>
                  <Space style={{ marginTop: 6 }} wrap>
                    {o.bookable && <Button size="small" type="primary" icon={<CalendarOutlined />} onClick={() => openBook(o, false)}>约课</Button>}
                    {o.waitlistable && <Button size="small" icon={<CalendarOutlined />} onClick={() => openBook(o, true)}>候补</Button>}
                    {o.mine && o.bookingId && (
                      <Popconfirm title="取消这节课的约课？" okText="确认取消" onConfirm={() => cancel(o)}>
                        <Button size="small" danger>取消约课</Button>
                      </Popconfirm>
                    )}
                  </Space>
                </div>
              ))}
            </List.Item>
          )}
        />
      </Card>

      <Modal
        open={target !== null}
        title={waitlist ? '候补这节课' : '约这节课'}
        onCancel={() => setTarget(null)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        okText={waitlist ? '加入候补' : '确认约课'}
        destroyOnClose
      >
        {target && (
          <>
            <Text strong style={{ display: 'block', marginBottom: 8 }}>
              {dateLabel(target.date)} {WEEKDAY_NAMES[target.weekday]} {target.startTime}–{target.endTime}　{target.project}　{target.coachName ?? ''}
            </Text>
            {waitlist && (
              <Text type="secondary" style={{ display: 'block', marginBottom: 8 }}>
                班级已满（上限 {target.capacity} 人）。加入候补后，有人请假或取消约课会按先后自动补进，并通知你。
              </Text>
            )}
            <Form form={form} layout="vertical" onFinish={submit}>
              <Form.Item
                name="fromClassId" label="调换哪一节原课程"
                extra="选填：这一周本人的固定课程还没上的，选一节调换，那一节就不再签到（只这一次，下周仍按原时间上课）"
              >
                <Radio.Group
                  options={[
                    { label: '不调换', value: NO_SWAP },
                    ...(target.fromOptions ?? []).map((f) => ({ label: f.label, value: f.classId })),
                  ]}
                />
              </Form.Item>
              <Form.Item name="remark" label="备注">
                <Input maxLength={100} placeholder="选填" />
              </Form.Item>
            </Form>
          </>
        )}
      </Modal>
    </div>
  )
}
