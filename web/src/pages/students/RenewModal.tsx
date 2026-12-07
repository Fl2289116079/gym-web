/** 续费对话框（PRD FR-05 / 4.5）：事务性续费 + 成功反馈。
 *  不限次卡（v1.2.0）：续费只延长有效期，不填课时；新到期时间必填 */
import { useEffect, useState } from 'react'
import { Alert, DatePicker, Form, Input, InputNumber, Modal, message } from 'antd'
import dayjs from 'dayjs'
import { studentApi } from '@/api/students'
import { fmtDate } from '@/utils/format'
import type { Student } from '@/types'

interface RenewForm {
  price: number
  lessonCount?: number
  expireDate?: dayjs.Dayjs
  remark?: string
}

export default function RenewModal(props: { student: Student; onCancel: () => void; onSaved: () => void }) {
  const { student, onCancel, onSaved } = props
  const unlimited = student.unlimited
  const [form] = Form.useForm<RenewForm>()
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<{ before: number; after: number; price: number; lessonCount: number; expireDate: string | null; unlimited: boolean } | null>(null)

  useEffect(() => {
    if (unlimited) {
      // 半年卡：默认在现有效期基础上再延半年（已过期的从今天起算），只延长有效期
      const base = dayjs(student.expireDate).isBefore(dayjs(), 'day') ? dayjs() : dayjs(student.expireDate)
      form.setFieldsValue({ expireDate: base.add(6, 'month') })
    } else {
      // 默认：+10 课时、新到期 = 当前到期 +3 月（对齐单机版 RenewalDialog）
      form.setFieldsValue({
        lessonCount: 10,
        expireDate: dayjs(student.expireDate).add(3, 'month'),
      })
    }
    setResult(null)
  }, [student, form, unlimited])

  const onFinish = async (values: RenewForm) => {
    setLoading(true)
    try {
      // 续费事务：课时累加 + 到期更新 + 留痕，原子完成（PRD 4.5 规则 2）
      const saved = await studentApi.renew(student.id, {
        price: values.price,
        // 不限次学员不传课时数（服务端记 0）
        lessonCount: unlimited ? undefined : values.lessonCount,
        expireDate: values.expireDate?.format('YYYY-MM-DD'),
        remark: values.remark?.trim() ?? '',
      })
      setResult({
        before: student.lessonCount,
        after: student.lessonCount + (values.lessonCount ?? 0),
        price: values.price,
        lessonCount: values.lessonCount ?? 0,
        expireDate: saved.expireDate ?? values.expireDate?.format('YYYY-MM-DD') ?? null,
        unlimited: saved.unlimited,
      })
      message.success(unlimited ? '续费成功：有效期已延长' : `续费成功：+${values.lessonCount} 课时`)
      onSaved()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Modal
      open
      title={`学员续费 - ${student.name}`}
      onCancel={onCancel}
      width={420}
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
          unlimited
            ? `半年卡不限次 ｜ 当前到期：${fmtDate(student.expireDate)}`
            : `当前剩余课时：${student.lessonCount} ｜ 当前到期：${fmtDate(student.expireDate)}`
        }
      />
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item
          name="price" label="续费价格（元）*"
          rules={[{ required: true, message: '续费价格不能为空' }, { type: 'number', min: 0 }]}
        >
          <InputNumber min={0} max={999999} precision={2} style={{ width: '100%' }} />
        </Form.Item>
        {!unlimited && (
          <Form.Item
            name="lessonCount" label="续费课时 *"
            rules={[{ required: true }, { type: 'integer', min: 1, message: '续费课时至少 1' }]}
          >
            <InputNumber min={1} max={9999} style={{ width: '100%' }} />
          </Form.Item>
        )}
        <Form.Item
          name="expireDate"
          label={unlimited ? '新到期时间 *' : '新到期时间'}
          extra={
            unlimited
              ? '不限次卡续费只延长有效期，须填写新到期时间'
              : '默认在现到期时间上加 3 个月；留空则只加课时、不修改到期时间'
          }
          rules={unlimited ? [{ required: true, message: '请选择新到期时间' }] : []}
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
