/** 阈值配置（PRD FR-14 / 4.12 规则 2）：课时预警阈值（默认 3）+ 临到期天数（默认 7） */
import { useEffect, useState } from 'react'
import { Button, Card, Form, InputNumber, Typography, message } from 'antd'
import { systemApi } from '@/api/system'
import type { SysConfig } from '@/types'

const { Text } = Typography

export default function SystemConfig() {
  const [form] = Form.useForm<SysConfig>()
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    systemApi.configGet().then((c) => form.setFieldsValue(c)).catch(() => undefined)
  }, [form])

  const onSave = async (values: SysConfig) => {
    setLoading(true)
    try {
      await systemApi.configUpdate(values)
      message.success('配置已保存，列表预警着色将按新阈值生效（PRD 4.3 规则 5）')
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Card title="预警阈值配置" style={{ maxWidth: 480 }}>
      <Text type="secondary" style={{ display: 'block', marginBottom: 16 }}>
        默认值继承单机版：课时阈值 3、临到期天数 7（PRD 4.3 / config.py 预警阈值）
      </Text>
      <Form form={form} layout="vertical" onFinish={onSave}>
        <Form.Item
          name="lowLessonThreshold" label="课时预警阈值（剩余课时 ≤ 该值时标黄）"
          rules={[{ required: true }, { type: 'integer', min: 0, max: 99 }]}
        >
          <InputNumber min={0} max={99} style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item
          name="nearExpireDays" label="临到期预警天数（距到期 ≤ 该值时标红）"
          rules={[{ required: true }, { type: 'integer', min: 0, max: 365 }]}
        >
          <InputNumber min={0} max={365} style={{ width: '100%' }} />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={loading}>保存配置</Button>
      </Form>
    </Card>
  )
}
