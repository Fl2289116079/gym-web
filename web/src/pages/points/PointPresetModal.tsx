/** 积分自定义快捷设置管理弹窗（v1.3.0）：分馆长/超管可新增、编辑、删除快捷项（名称 + 增/减分值），
 *  配置完成后自动显示在积分页，方便日后一键增减。 */
import { modalWidth } from '@/utils/responsive'
import { useState } from 'react'
import { Button, Divider, Form, Input, InputNumber, Modal, Popconfirm, Radio, Space, Table, Tag, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined } from '@ant-design/icons'
import { pointsApi } from '@/api/system'
import type { PointPreset } from '@/types'

const { Text } = Typography

interface PresetForm {
  name: string
  mode: 'add' | 'deduct'
  points: number
  sort?: number
}

export default function PointPresetModal(props: {
  open: boolean
  presets: PointPreset[]
  onClose: () => void
  onChanged: () => void
}) {
  const { open, presets, onClose, onChanged } = props
  const [form] = Form.useForm<PresetForm>()
  const [editing, setEditing] = useState<PointPreset | null>(null)
  const [saving, setSaving] = useState(false)

  const startEdit = (row: PointPreset) => {
    setEditing(row)
    form.setFieldsValue({
      name: row.name,
      mode: row.delta >= 0 ? 'add' : 'deduct',
      points: Math.abs(row.delta),
      sort: row.sort,
    })
  }

  const resetForm = () => {
    setEditing(null)
    form.resetFields()
    form.setFieldsValue({ mode: 'add', sort: 0 })
  }

  const onFinish = async (values: PresetForm) => {
    const signedDelta = values.mode === 'deduct' ? -Math.abs(values.points) : Math.abs(values.points)
    setSaving(true)
    try {
      const payload = { name: values.name.trim(), delta: signedDelta, sort: values.sort ?? 0 }
      if (editing) {
        await pointsApi.updatePreset(editing.id, payload)
        message.success('快捷项已更新')
      } else {
        await pointsApi.createPreset(payload)
        message.success('快捷项已添加')
      }
      resetForm()
      onChanged()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const handleDelete = async (row: PointPreset) => {
    try {
      await pointsApi.deletePreset(row.id)
      message.success(`已删除「${row.name}」`)
      if (editing?.id === row.id) resetForm()
      onChanged()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<PointPreset> = [
    { title: '快捷项名称', dataIndex: 'name' },
    {
      title: '分值变动', dataIndex: 'delta', width: 110,
      render: (d: number) => (
        <Tag color={d > 0 ? 'green' : 'red'}>{d > 0 ? `+${d}` : d}</Tag>
      ),
    },
    {
      title: '操作', key: 'op', width: 120,
      render: (_, r) => (
        <Space size={4}>
          <Button type="link" size="small" onClick={() => startEdit(r)}>编辑</Button>
          <Popconfirm title={`确认删除「${r.name}」？`} onConfirm={() => handleDelete(r)}>
            <Button type="link" size="small" danger>删除</Button>
          </Popconfirm>
        </Space>
      ),
    },
  ]

  return (
    <Modal
      open={open}
      title="积分自定义快捷设置"
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
      width={modalWidth(560)}
      destroyOnClose
    >
      <Text type="secondary" style={{ display: 'block', marginBottom: 12 }}>
        设置常用的积分增减项目后，会直接显示在积分页面，选择学员后点击即可一键增减。
      </Text>

      <Form
        form={form}
        layout="vertical"
        initialValues={{ mode: 'add', sort: 0 }}
        onFinish={onFinish}
      >
        <Form.Item
          name="name"
          label="快捷项名称 *"
          rules={[{ required: true, message: '请输入快捷项名称' }, { max: 50, message: '不超过 50 个字' }]}
        >
          <Input placeholder="如：全勤奖励、考级通过、兑换礼品、迟到扣分" maxLength={50} />
        </Form.Item>
        <Space align="start" wrap style={{ width: '100%' }}>
          <Form.Item name="mode" label="增减方式 *" rules={[{ required: true }]}>
            <Radio.Group
              options={[
                { label: '增加积分', value: 'add' },
                { label: '扣减积分', value: 'deduct' },
              ]}
            />
          </Form.Item>
          <Form.Item
            name="points"
            label="积分分值 *"
            rules={[{ required: true, message: '请输入分值' }, { type: 'integer', min: 1, max: 100000 }]}
          >
            <InputNumber min={1} max={100000} precision={0} placeholder="如 50" style={{ width: 140 }} />
          </Form.Item>
        </Space>
        <Space>
          <Button type="primary" htmlType="submit" icon={<PlusOutlined />} loading={saving}>
            {editing ? '保存修改' : '添加快捷项'}
          </Button>
          {editing && <Button onClick={resetForm}>取消编辑</Button>}
        </Space>
      </Form>

      <Divider style={{ margin: '16px 0 12px' }} />
      <Table
        rowKey="id"
        size="small"
        columns={columns}
        dataSource={presets}
        pagination={false}
        locale={{ emptyText: '暂未配置快捷项' }}
      />
    </Modal>
  )
}
