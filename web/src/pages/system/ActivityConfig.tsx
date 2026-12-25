/** 活动配置（v2.3.1，PRD 4.17）：篝火晚会是限时的活动页，超管在这里控制显示/开放角色/晚会标题。
 *  保存后各端菜单与入口在切页或窗口聚焦时自动刷新，隐藏后活动页直达地址也会被拦回首页。 */
import { useEffect, useState } from 'react'
import { Button, Card, Checkbox, Form, Input, Space, Switch, Typography, message } from 'antd'
import { FireOutlined } from '@ant-design/icons'
import { activityApi, type ActivityConfig } from '@/api/activity'
import { ROLE_LABEL } from '@/types'
import type { Role } from '@/types'

const { Text } = Typography

const ROLE_OPTIONS = (Object.keys(ROLE_LABEL) as Role[]).map((r) => ({
  label: ROLE_LABEL[r],
  value: r,
}))

export default function SystemActivity() {
  const [form] = Form.useForm<ActivityConfig>()
  const [loading, setLoading] = useState(false)
  const [enabled, setEnabled] = useState(true)

  useEffect(() => {
    activityApi
      .bonfireConfig()
      .then((c) => {
        form.setFieldsValue(c)
        setEnabled(c.enabled)
      })
      .catch(() => undefined)
  }, [form])

  const onSave = async (values: ActivityConfig) => {
    setLoading(true)
    try {
      await activityApi.bonfireConfigUpdate(values)
      message.success('活动配置已保存，各端入口在切换页面或窗口聚焦后生效')
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Card title={<Space><FireOutlined style={{ color: '#ff6a00' }} />活动配置（篝火晚会）</Space>} style={{ maxWidth: 560 }}>
      <Text type="secondary" style={{ display: 'block', marginBottom: 16 }}>
        篝火晚会是限时的活动展示页：开放后菜单里会出现「活动」，点开是全屏的篝火画面（带柴火声）。活动结束后把开关关掉即可整体隐藏，不影响任何业务数据。
      </Text>
      <Form form={form} layout="vertical" onFinish={onSave}>
        <Form.Item name="enabled" label="显示活动" valuePropName="checked" initialValue={true}>
          <Switch
            checkedChildren="显示"
            unCheckedChildren="隐藏"
            onChange={(v) => setEnabled(v)}
          />
        </Form.Item>
        <Form.Item
          name="roles"
          label="开放人员（谁能看到「活动」入口）"
          initialValue={['SUPER_ADMIN', 'BRANCH_ADMIN']}
          rules={[{ required: enabled, message: '开放后请至少勾选一个角色' }]}
        >
          <Checkbox.Group options={ROLE_OPTIONS} disabled={!enabled} />
        </Form.Item>
        <Form.Item
          name="title"
          label="晚会标题（活动页全屏展示）"
          initialValue="篝火晚会"
          rules={[{ required: true, whitespace: true, message: '请填写晚会标题' }, { max: 30, message: '标题不能超过 30 个字' }]}
        >
          <Input maxLength={30} showCount placeholder="篝火晚会" disabled={!enabled} />
        </Form.Item>
        <Space>
          <Button type="primary" htmlType="submit" loading={loading}>
            保存
          </Button>
          <Button onClick={() => window.open('/activity/bonfire', '_blank')}>预览活动页</Button>
        </Space>
      </Form>
    </Card>
  )
}
