/** 教练管理（PRD FR-04 / 4.4）：教练账号 CRUD + 停用 + 学员指派 */
import { useCallback, useEffect, useState } from 'react'
import {
  Button, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { coachApi, studentApi } from '@/api/students'
import { fmtDateTime } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import type { Coach, Student } from '@/types'

const { Text } = Typography

interface CoachForm {
  name: string
  phone: string
  initialPassword?: string
  remark?: string
}

export default function Coaches() {
  const [rows, setRows] = useState<Coach[]>([])
  const [loading, setLoading] = useState(false)
  const [formOpen, setFormOpen] = useState(false)
  const [form] = Form.useForm<CoachForm>()
  const [keyword, setKeyword] = useState('')
  const isMobile = useIsMobile()

  // 学员指派（PRD 4.4 规则 3：批量改派）
  const [assignOpen, setAssignOpen] = useState(false)
  const [students, setStudents] = useState<Student[]>([])
  const [assignTarget, setAssignTarget] = useState<Coach | null>(null)
  const [assignCoachId, setAssignCoachId] = useState<number | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await coachApi.list(keyword || undefined))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [keyword])

  useEffect(() => {
    load()
  }, [load])

  const openCreate = () => {
    form.resetFields()
    // 默认初始密码统一为 123456（PRD 6.5.6 规则 2）
    form.setFieldsValue({ initialPassword: '123456' })
    setFormOpen(true)
  }

  const onCreate = async (values: CoachForm) => {
    try {
      // 提示用后端实际生效的密码，不用表单值（此前改过表单值时提示的密码登不上，QA D-7）
      const created = await coachApi.create({ ...values, name: values.name.trim(), phone: values.phone.trim() })
      message.success(`教练已创建，登录手机号：${values.phone.trim()}，初始密码：${created.initialPassword}（请线下告知教练）`)
      setFormOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const toggleStatus = async (coach: Coach) => {
    try {
      await coachApi.update(coach.id, {
        name: coach.name,
        phone: coach.phone,
        remark: coach.remark,
        status: coach.status === 1 ? 0 : 1,
      })
      message.success(coach.status === 1 ? '教练已停用（名下学员可改派其他教练）' : '教练已启用')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const openAssign = async (coach: Coach) => {
    setAssignTarget(coach)
    setAssignCoachId(coach.id)
    try {
      const data = await studentApi.listAll()
      setStudents(data)
    } catch {
      /* 拦截器已提示 */
    }
    setAssignOpen(true)
  }

  const doAssign = async (studentIds: number[]) => {
    if (studentIds.length === 0) {
      message.info('请勾选要指派的学员')
      return
    }
    try {
      await studentApi.assignCoach(studentIds, assignCoachId)
      message.success(`已指派 ${studentIds.length} 名学员给 ${assignTarget?.name}`)
      setAssignOpen(false)
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<Coach> = [
    { title: '姓名', dataIndex: 'name', width: 100 },
    { title: '登录手机号', dataIndex: 'phone', width: 130 },
    { title: '名下学员', dataIndex: 'studentCount', width: 90, render: (v: number) => `${v} 人` },
    {
      title: '状态', dataIndex: 'status', width: 90,
      render: (s: number) => (s === 1 ? <Tag color="green">在职</Tag> : <Tag color="red">停用</Tag>),
    },
    { title: '备注', dataIndex: 'remark', ellipsis: true },
    { title: '创建时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    {
      title: '操作', key: 'op', width: 220,
      render: (_, r) => (
        <Space size={4}>
          <Button type="link" size="small" onClick={() => openAssign(r)}>学员指派</Button>
          <Popconfirm
            title={r.status === 1 ? '停用该教练账号？' : '重新启用该教练？'}
            description={r.status === 1 ? '停用后无法登录；名下学员可改派其他教练（PRD 4.4）' : undefined}
            onConfirm={() => toggleStatus(r)}
          >
            <Button type="link" size="small" danger={r.status === 1}>
              {r.status === 1 ? '停用' : '启用'}
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ]

  return (
    <PageCard
      title="教练管理"
      tools={
        <>
          <Input.Search size="small" style={{ width: 160 }} placeholder="姓名/手机号" allowClear onSearch={setKeyword} />
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openCreate}>新建教练</Button>
        </>
      }
    >
      <Table
        rowKey="id"
        size="middle"
        loading={loading}
        columns={isMobile ? mobileColumns(columns) : columns}
        dataSource={rows}
        pagination={false}
        // 手机窄屏才横向滚动，桌面保持列宽自适应
        scroll={isMobile ? { x: 800 } : undefined}
      />
      <Text type="secondary" style={{ marginTop: 8, display: 'inline-block' }}>
        教练账号创建后下发初始密码，可直接登录使用；教练登录仅能查看所带学员（数据范围隔离，PRD 3.2）
      </Text>

      <Modal
        open={formOpen}
        title="新建教练账号"
        onCancel={() => setFormOpen(false)}
        onOk={() => form.submit()}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onCreate}>
          <Form.Item name="name" label="教练姓名 *" rules={[{ required: true, message: '姓名不能为空' }]}>
            <Input maxLength={50} />
          </Form.Item>
          <Form.Item
            name="phone" label="登录手机号 *"
            rules={[{ required: true, message: '手机号不能为空' }, { pattern: /^1\d{10}$/, message: '请输入 11 位手机号' }]}
          >
            <Input maxLength={11} />
          </Form.Item>
          <Form.Item
            name="initialPassword" label="初始密码 *"
            extra="创建时下发给教练，可直接登录使用（PRD 3.3 规则 2）"
            rules={[{ required: true, message: '初始密码不能为空' }]}
          >
            <Input.Password />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} maxLength={200} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        open={assignOpen}
        title={`学员指派 - ${assignTarget?.name ?? ''}`}
        onCancel={() => setAssignOpen(false)}
        onOk={() => {
          const table = document.querySelector<HTMLDivElement>('.ant-table-wrapper')
          void table
          message.info('请在下方表格勾选学员后点击确认')
        }}
        width={600}
        footer={[
          <Button key="cancel" onClick={() => setAssignOpen(false)}>取消</Button>,
          <Button
            key="ok" type="primary"
            onClick={() => {
              const keys = assignSelection
              doAssign(keys)
            }}
          >
            确认指派
          </Button>,
        ]}
      >
        <p style={{ marginBottom: 8 }}>
          勾选学员并指定教练（支持批量改派，PRD 4.4 规则 3）；当前指派给：
          <Select
            size="small"
            style={{ width: 120, marginLeft: 8 }}
            value={assignCoachId ?? undefined}
            onChange={setAssignCoachId}
            options={rows.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))}
          />
        </p>
        <Table
          rowKey="id"
          size="small"
          dataSource={students}
          columns={[
            { title: '姓名', dataIndex: 'name' },
            { title: '项目', dataIndex: 'project' },
            { title: '当前教练', dataIndex: 'coachName', render: (v: string | null) => v ?? '未分配' },
          ]}
          pagination={{ pageSize: 8 }}
          rowSelection={{
            selectedRowKeys: assignSelection,
            onChange: (keys) => setAssignSelection(keys as number[]),
          }}
        />
      </Modal>
    </PageCard>
  )
}

/** 指派勾选状态（组件内受控需要提升为模块级避免闭包丢失） */
let assignSelection: number[] = []
const setAssignSelection = (keys: number[]) => { assignSelection = keys }
