/** 分馆管理（v1.5.0，仅超管）：数据按分馆隔离后，超级管理员在这里维护分馆——
 *  新增分馆、修改名称、启用 / 停用。分馆长只看得到本馆的学员、教练和积分等数据，只有超管能看所有分馆 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, Form, Input, Modal, Popconfirm, Space, Table, Tag, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { branchApi } from '@/api/system'
import { useIsMobile } from '@/utils/responsive'
import type { Branch } from '@/types'

const { Text } = Typography

export default function SystemBranches() {
  const isMobile = useIsMobile()
  const [rows, setRows] = useState<Branch[]>([])
  const [loading, setLoading] = useState(true)
  const [createOpen, setCreateOpen] = useState(false)
  const [editing, setEditing] = useState<Branch | null>(null)
  const [saving, setSaving] = useState(false)
  const [createForm] = Form.useForm<{ name: string }>()
  const [editForm] = Form.useForm<{ name: string }>()

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await branchApi.list())
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  const create = async ({ name }: { name: string }) => {
    setSaving(true)
    try {
      await branchApi.create(name.trim())
      message.success(`已新增分馆：${name.trim()}`)
      setCreateOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const saveEdit = async ({ name }: { name: string }) => {
    if (!editing) return
    setSaving(true)
    try {
      await branchApi.update(editing.id, { name: name.trim() })
      message.success('已保存')
      setEditing(null)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const setStatus = async (b: Branch, status: number) => {
    try {
      await branchApi.update(b.id, { status })
      message.success(status === 1 ? `已启用：${b.name}` : `已停用：${b.name}`)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<Branch> = [
    { title: 'ID', dataIndex: 'id', width: 70 },
    {
      title: '分馆名称', dataIndex: 'name',
      render: (v: string) => <Text strong>{v}</Text>,
    },
    {
      title: '状态', dataIndex: 'status', width: 90,
      render: (v: number) => (v === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">已停用</Tag>),
    },
    {
      title: '操作', key: 'op', width: isMobile ? 140 : 160,
      render: (_, b) => (
        <Space size={0}>
          <Button
            type="link"
            size="small"
            onClick={() => {
              editForm.setFieldsValue({ name: b.name })
              setEditing(b)
            }}
          >
            修改名称
          </Button>
          {b.status === 1 ? (
            <Popconfirm
              title="停用这个分馆？"
              description="停用后不能再给这个分馆建账号，学员、教练数据保留"
              okText="确认停用"
              okButtonProps={{ danger: true }}
              onConfirm={() => setStatus(b, 0)}
            >
              <Button type="link" size="small" danger>停用</Button>
            </Popconfirm>
          ) : (
            <Button type="link" size="small" onClick={() => setStatus(b, 1)}>启用</Button>
          )}
        </Space>
      ),
    },
  ]

  return (
    <Card
      title="分馆管理"
      extra={(
        <Space>
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={() => { createForm.resetFields(); setCreateOpen(true) }}>
            新增分馆
          </Button>
        </Space>
      )}
    >
      <Table
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={false}
        scroll={isMobile ? { x: 480 } : undefined}
      />
      <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
        每个分馆有自己的分馆长、教练和学员；分馆长登录后只看得到本馆的数据，超级管理员能看所有分馆，并在学员、教练、排课里按分馆查看。
      </Text>

      <Modal
        open={createOpen}
        title="新增分馆"
        onCancel={() => setCreateOpen(false)}
        onOk={() => createForm.submit()}
        confirmLoading={saving}
        okText="确认新增"
        destroyOnClose
      >
        <Form form={createForm} layout="vertical" onFinish={create}>
          <Form.Item name="name" label="分馆名称" rules={[{ required: true, whitespace: true, message: '请输入分馆名称' }]}>
            <Input maxLength={50} placeholder="如：总馆" />
          </Form.Item>
        </Form>
        <Text type="secondary" style={{ fontSize: 12 }}>建好分馆后，在「账号管理」里给这个分馆新建分馆长账号</Text>
      </Modal>

      <Modal
        open={editing !== null}
        title={`修改分馆名称${editing ? `：${editing.name}` : ''}`}
        onCancel={() => setEditing(null)}
        onOk={() => editForm.submit()}
        confirmLoading={saving}
        okText="保存"
        destroyOnClose
      >
        <Form form={editForm} layout="vertical" onFinish={saveEdit}>
          <Form.Item name="name" label="分馆名称" rules={[{ required: true, whitespace: true, message: '请输入分馆名称' }]}>
            <Input maxLength={50} />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  )
}
