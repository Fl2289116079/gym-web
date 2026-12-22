/** 续费对话框（PRD FR-05 / 4.5）：事务性续费 + 成功反馈。
 *  v1.3.0：续费时无论原先是限次卡还是不限次卡，均可重新选择限次（课时卡）或不限次（半年卡） */
import { modalWidth } from '@/utils/responsive'
import { useEffect, useState } from 'react'
import { Alert, DatePicker, Form, Input, InputNumber, Modal, Radio, message } from 'antd'
import dayjs from 'dayjs'
import { studentApi } from '@/api/students'
import { fmtDate } from '@/utils/format'
import type { Student } from '@/types'

interface RenewForm {
  unlimited: boolean
  price: number
  lessonCount?: number
  expireDate?: dayjs.Dayjs
  remark?: string
}

function defaultExpireFor(student: Student, targetUnlimited: boolean): dayjs.Dayjs {
  const currentExpire = dayjs(student.expireDate)
  const base = currentExpire.isValid() && !currentExpire.isBefore(dayjs(), 'day') ? currentExpire : dayjs()
  return targetUnlimited ? base.add(6, 'month') : base.add(3, 'month')
}

export default function RenewModal(props: { student: Student; onCancel: () => void; onSaved: () => void }) {
  const { student, onCancel, onSaved } = props
  const [form] = Form.useForm<RenewForm>()
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<{ before: number; after: number; price: number; lessonCount: number; expireDate: string | null; unlimited: boolean } | null>(null)
  const selectedUnlimited = Form.useWatch('unlimited', form) ?? student.unlimited

  useEffect(() => {
    form.setFieldsValue({
      unlimited: student.unlimited,
      lessonCount: student.unlimited ? undefined : 10,
      expireDate: defaultExpireFor(student, student.unlimited),
    })
    setResult(null)
  }, [student, form])

  const handleCardTypeChange = (nextUnlimited: boolean) => {
    form.setFieldsValue({
      unlimited: nextUnlimited,
      lessonCount: nextUnlimited ? undefined : (form.getFieldValue('lessonCount') ?? 10),
      expireDate: defaultExpireFor(student, nextUnlimited),
    })
  }

  const onFinish = async (values: RenewForm) => {
    setLoading(true)
    try {
      const targetUnlimited = Boolean(values.unlimited)
      // 续费事务：卡类型 + 课时 + 到期更新 + 留痕，原子完成（PRD 4.5 规则 2）
      const saved = await studentApi.renew(student.id, {
        price: values.price,
        unlimited: targetUnlimited,
        lessonCount: targetUnlimited ? undefined : values.lessonCount,
        expireDate: values.expireDate?.format('YYYY-MM-DD'),
        remark: values.remark?.trim() ?? '',
      })
      setResult({
        before: saved.before,
        after: saved.after,
        price: values.price,
        lessonCount: saved.lessonCount,
        expireDate: saved.expireDate ?? values.expireDate?.format('YYYY-MM-DD') ?? null,
        unlimited: saved.unlimited,
      })
      message.success(targetUnlimited ? '续费成功：已按不限次卡更新有效期' : `续费成功：+${values.lessonCount} 课时`)
      onSaved()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  const switchingLimitedToUnlimited = !student.unlimited && selectedUnlimited && student.lessonCount > 0

  return (
    <Modal
      open
      title={`学员续费 - ${student.name}`}
      onCancel={onCancel}
      width={modalWidth(440)}
      destroyOnClose
      onOk={() => form.submit()}
      confirmLoading={loading}
      okText="确认续费"
    >
      <Alert
        type="info"
        style={{ marginBottom: 16 }}
        message={`${student.name} ｜ ${student.project}`}
        description={
          student.unlimited
            ? `原卡类型：不限次卡 ｜ 当前到期：${fmtDate(student.expireDate)}`
            : `原卡类型：限次卡（剩余 ${student.lessonCount} 课时） ｜ 当前到期：${fmtDate(student.expireDate)}`
        }
      />
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item name="unlimited" label="本次续费卡类型 *" rules={[{ required: true }]}>
          <Radio.Group
            onChange={(e) => handleCardTypeChange(Boolean(e.target.value))}
            options={[
              { label: '限次（课时卡）', value: false },
              { label: '不限次（半年卡）', value: true },
            ]}
          />
        </Form.Item>
        {switchingLimitedToUnlimited && (
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 16 }}
            message={`切换为不限次卡后，原剩余 ${student.lessonCount} 课时将清零，后续按有效期签到。`}
          />
        )}
        <Form.Item
          name="price" label="续费价格（元）*"
          rules={[{ required: true, message: '续费价格不能为空' }, { type: 'number', min: 0 }]}
        >
          <InputNumber min={0} max={999999} precision={2} style={{ width: '100%' }} />
        </Form.Item>
        {!selectedUnlimited && (
          <Form.Item
            name="lessonCount" label="续费课时 *"
            rules={[{ required: true, message: '请输入续费课时' }, { type: 'number', min: 0.5, message: '续费课时至少 0.5' }]}
            extra="按 0.5 递增（如 10、10.5）"
          >
            <InputNumber min={0.5} max={9999} step={0.5} style={{ width: '100%' }} />
          </Form.Item>
        )}
        <Form.Item
          name="expireDate"
          label={selectedUnlimited ? '新到期时间 *' : '新到期时间'}
          extra={
            selectedUnlimited
              ? '不限次卡续费只延长有效期，须填写新到期时间'
              : '默认在现到期时间上加 3 个月；留空则只加课时、不修改到期时间'
          }
          rules={selectedUnlimited ? [{ required: true, message: '请选择新到期时间' }] : []}
        >
          <DatePicker style={{ width: '100%' }} format="YYYY-MM-DD" />
        </Form.Item>
        <Form.Item name="remark" label="备注">
          <Input.TextArea rows={2} maxLength={200} />
        </Form.Item>
      </Form>
      {result && (
        <Alert
          type="success"
          style={{ marginTop: 8 }}
          message="续费成功"
          description={
            result.unlimited
              ? `续费价格：¥${result.price.toFixed(2)}\n新到期时间：${fmtDate(result.expireDate)}`
              : `续费价格：¥${result.price.toFixed(2)}\n课时变化：${result.before} → ${result.after} 课时（+${result.lessonCount}）\n新到期时间：${fmtDate(result.expireDate)}`
          }
        />
      )}
    </Modal>
  )
}
