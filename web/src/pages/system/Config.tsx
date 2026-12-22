/** 阈值配置（PRD FR-14 / 4.12 规则 2）：课时预警阈值（默认 3）+ 临到期天数（默认 7）。
 *  保存后立即刷新全站的阈值缓存：其它账号（分馆长、教练、学员）的页面在下次进入或切回窗口时按新阈值计算。
 *  v1.4.0：增加「每日上课积分」（每个自然日首次签到消课获得的积分，默认 300，0 表示不发） */
import { useEffect, useState } from 'react'
import { Button, Card, Form, InputNumber, Typography, message } from 'antd'
import { systemApi } from '@/api/system'
import { useConfigStore } from '@/stores/config'
import type { SysConfig } from '@/types'

const { Text } = Typography
/** 旧版接口不返回这一项时的兜底值，与后端默认一致 */
const DEFAULT_DAILY_POINT_REWARD = 300

export default function SystemConfig() {
  const [form] = Form.useForm<SysConfig>()
  const [loading, setLoading] = useState(false)
  const loadConfig = useConfigStore((s) => s.load)

  useEffect(() => {
    systemApi
      .configGet()
      .then((c) => form.setFieldsValue({ ...c, dailyPointReward: c.dailyPointReward ?? DEFAULT_DAILY_POINT_REWARD }))
      .catch(() => undefined)
  }, [form])

  const onSave = async (values: SysConfig) => {
    setLoading(true)
    try {
      await systemApi.configUpdate(values)
      // 本机立即生效；其它账号的页面在切换页面或窗口重新获得焦点时自动拉取新阈值
      await loadConfig()
      message.success('配置已保存，全部账号的预警着色将按新阈值生效（PRD 4.3 规则 5）')
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Card title="预警阈值与上课积分" style={{ maxWidth: 480 }}>
      <Text type="secondary" style={{ display: 'block', marginBottom: 16 }}>
        默认值继承单机版：课时阈值 3、临到期天数 7（PRD 4.3）。保存后对全馆所有账号生效；不限次卡学员没有课时余额，只按到期天数预警。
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
        <Form.Item
          name="dailyPointReward" label="每日上课积分"
          extra="每名学员每个自然日首次签到消课获得的积分，默认 300；填 0 表示签到不发积分。修改后立即对全馆学员生效"
          rules={[
            { required: true, message: '请填写每日上课积分' },
            { type: 'integer', min: 0, max: 100000, message: '请输入 0–100000 的整数' },
          ]}
        >
          <InputNumber min={0} max={100000} precision={0} style={{ width: '100%' }} />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={loading}>保存配置</Button>
      </Form>
    </Card>
  )
}
