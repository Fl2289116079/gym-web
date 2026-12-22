/** 超管更新日志与版本数据回档（v1.3.0，仅 SUPER_ADMIN 可访问）：
 *  1) 数据版本存档列表（最多保留 3 个版本，支持手工存档与输入超管密码确认回档；默认由服务端开关保护）；
 *  2) 系统历史版本更新日志查看。 */
import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, Form, Input, Modal, Space, Table, Tag, Timeline, Tooltip, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { HistoryOutlined, PlusOutlined, ReloadOutlined, RollbackOutlined } from '@ant-design/icons'
import { versionApi } from '@/api/system'
import { useConfigStore } from '@/stores/config'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import type { SnapshotItem, SnapshotOverview, VersionLog } from '@/types'

const { Text, Title } = Typography

const TRIGGER_LABEL: Record<SnapshotItem['triggerType'], { label: string; color: string }> = {
  VERSION: { label: '版本自动存档', color: 'blue' },
  MANUAL: { label: '手工存档', color: 'green' },
  PRE_ROLLBACK: { label: '回档前保护', color: 'orange' },
}

export default function SystemVersions() {
  const isMobile = useIsMobile()
  const [changelog, setChangelog] = useState<VersionLog[]>([])
  const [overview, setOverview] = useState<SnapshotOverview | null>(null)
  const [loading, setLoading] = useState(true)

  const [createOpen, setCreateOpen] = useState(false)
  const [createTitle, setCreateTitle] = useState('')
  const [creating, setCreating] = useState(false)

  const [rollbackTarget, setRollbackTarget] = useState<SnapshotItem | null>(null)
  const [rollbackForm] = Form.useForm<{ password: string }>()
  const [rollingBack, setRollingBack] = useState(false)

  const reloadConfig = useConfigStore((s) => s.load)
  const reloadDict = useDictStore((s) => s.load)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const [logs, snaps] = await Promise.all([
        versionApi.changelog(),
        versionApi.snapshots(),
      ])
      setChangelog(logs)
      setOverview(snaps)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  const handleCreateSnapshot = async () => {
    setCreating(true)
    try {
      await versionApi.createSnapshot(createTitle.trim() || undefined)
      message.success('已创建当前数据存档')
      setCreateOpen(false)
      setCreateTitle('')
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setCreating(false)
    }
  }

  const handleRollback = async (values: { password: string }) => {
    if (!rollbackTarget) return
    setRollingBack(true)
    try {
      const res = await versionApi.rollback(rollbackTarget.id, values.password)
      message.success(
        `回档成功：已恢复至「${res.title}」（${res.studentCount} 名学员 / ${res.consumptionCount} 条消课 / ${res.renewalCount} 条续费）`,
      )
      setRollbackTarget(null)
      rollbackForm.resetFields()
      reloadConfig()
      reloadDict().catch(() => undefined)
      load()
    } catch {
      /* 拦截器已提示（含密码错误） */
    } finally {
      setRollingBack(false)
    }
  }

  const columns: ColumnsType<SnapshotItem> = [
    {
      title: '版本', dataIndex: 'versionTag', width: 90,
      render: (v: string) => <Tag color="geekblue">{v}</Tag>,
    },
    { title: '存档说明', dataIndex: 'title', width: 220 },
    {
      title: '类型', dataIndex: 'triggerType', width: 120,
      render: (t: SnapshotItem['triggerType']) => {
        const meta = TRIGGER_LABEL[t] ?? { label: t, color: 'default' }
        return <Tag color={meta.color}>{meta.label}</Tag>
      },
    },
    {
      title: '数据摘要', dataIndex: 'summary', width: 240,
      render: (s: Record<string, number>) => (
        <Text type="secondary" style={{ fontSize: 12 }}>
          学员 {s?.students ?? 0} ｜ 消课 {s?.consumptions ?? 0} ｜ 续费 {s?.renewals ?? 0} ｜ 积分流水 {s?.pointLogs ?? 0}
        </Text>
      ),
    },
    { title: '存档时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    { title: '操作人', dataIndex: 'operatorName', width: 90 },
    {
      title: '操作', key: 'op', width: 130,
      render: (_, r) => {
        const enabled = Boolean(overview?.rollbackEnabled)
        const btn = (
          <Button
            size="small"
            danger
            icon={<RollbackOutlined />}
            disabled={!enabled}
            onClick={() => {
              rollbackForm.resetFields()
              setRollbackTarget(r)
            }}
          >
            回档到此版本
          </Button>
        )
        return enabled ? btn : (
          <Tooltip title="数据回档开关当前关闭，确认回档口径后可在服务端开启">
            <span>{btn}</span>
          </Tooltip>
        )
      },
    },
  ]

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Card
        title={
          <Space>
            <HistoryOutlined />
            <span>数据版本存档与回档（最多保留 {overview?.maxSnapshots ?? 3} 个版本）</span>
            {overview?.currentVersion && <Tag color="blue">当前版本 {overview.currentVersion}</Tag>}
          </Space>
        }
        extra={
          <Space>
            <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
            <Button type="primary" size="small" icon={<PlusOutlined />} onClick={() => setCreateOpen(true)}>
              新建数据存档
            </Button>
          </Space>
        }
      >
        {overview && !overview.rollbackEnabled && (
          <Alert
            type="info"
            showIcon
            style={{ marginBottom: 14 }}
            message="版本数据存档已启用（自动保留最近 3 个版本）；「回档」执行入口当前处于安全关闭状态"
            description="为避免回档口径（只回退数据 / 回退程序 / 两者一起）确认前发生误覆盖，回档接口默认关闭。确认口径后在服务器环境变量开启 GYM_ROLLBACK_ENABLED=true 并重启即可启用。"
          />
        )}
        {overview && overview.rollbackEnabled && (
          <Alert
            type="warning"
            showIcon
            style={{ marginBottom: 14 }}
            message="回档将把全馆业务数据恢复到目标存档时刻，需输入超级管理员密码确认；回档前会自动留存一份当前数据供撤销，同时其他在线账号需重新登录。"
          />
        )}
        <Table
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={overview?.snapshots ?? []}
          pagination={false}
          locale={{ emptyText: '暂无数据版本存档' }}
          scroll={isMobile ? { x: 980 } : undefined}
        />
      </Card>

      <Card title="系统更新日志" loading={loading}>
        <Timeline
          items={changelog.map((item) => ({
            color: item.current ? 'blue' : 'gray',
            children: (
              <div style={{ paddingBottom: 8 }}>
                <Space size={8} wrap>
                  <Title level={5} style={{ margin: 0 }}>{item.version}</Title>
                  {item.current && <Tag color="blue">当前版本</Tag>}
                  <Text type="secondary">{item.releaseDate}</Text>
                </Space>
                {item.summary && (
                  <Text type="secondary" style={{ display: 'block', margin: '6px 0 8px' }}>
                    {item.summary}
                  </Text>
                )}
                <ChangeList label="新增" color="green" items={item.added} />
                <ChangeList label="变更" color="blue" items={item.changed} />
                <ChangeList label="修复" color="orange" items={item.fixed} />
                <ChangeList label="移除" color="red" items={item.removed} />
              </div>
            ),
          }))}
        />
      </Card>

      {/* 手工创建数据存档 */}
      <Modal
        open={createOpen}
        title="新建数据存档"
        onCancel={() => setCreateOpen(false)}
        onOk={handleCreateSnapshot}
        confirmLoading={creating}
        okText="立即存档"
      >
        <Text type="secondary" style={{ display: 'block', marginBottom: 12 }}>
          系统最多保留最近 {overview?.maxSnapshots ?? 3} 个版本的数据存档，超出时会自动清理最早的存档。
        </Text>
        <Input
          value={createTitle}
          onChange={(e) => setCreateTitle(e.target.value)}
          placeholder="存档说明（选填，如：月底结算前存档）"
          maxLength={100}
        />
      </Modal>

      {/* 密码确认回档弹窗 */}
      <Modal
        open={Boolean(rollbackTarget)}
        title="确认数据回档"
        onCancel={() => { setRollbackTarget(null); rollbackForm.resetFields() }}
        onOk={() => rollbackForm.submit()}
        okText="确认回档"
        okButtonProps={{ danger: true }}
        confirmLoading={rollingBack}
        destroyOnClose
      >
        {rollbackTarget && (
          <>
            <Alert
              type="error"
              showIcon
              style={{ marginBottom: 16 }}
              message={`即将回档至：${rollbackTarget.versionTag} · ${rollbackTarget.title}`}
              description="该操作会用所选版本的数据覆盖当前业务数据（学员、消课、续费、积分、排课等）；回档前会自动留存当前数据快照，操作日志与超级管理员账号保持不变，其他在线账号将退出重新登录。"
            />
            <Form form={rollbackForm} layout="vertical" onFinish={handleRollback}>
              <Form.Item
                name="password"
                label="请输入超级管理员密码确认 *"
                rules={[{ required: true, message: '请输入超级管理员密码' }]}
              >
                <Input.Password placeholder="输入当前超级管理员登录密码" autoComplete="current-password" />
              </Form.Item>
            </Form>
          </>
        )}
      </Modal>
    </Space>
  )
}

function ChangeList(props: { label: string; color: string; items: string[] }) {
  if (!props.items || props.items.length === 0) return null
  return (
    <div style={{ marginBottom: 6 }}>
      <Tag color={props.color} style={{ marginBottom: 4 }}>{props.label}</Tag>
      <ul style={{ margin: '2px 0 0', paddingLeft: 20 }}>
        {props.items.map((text, idx) => (
          <li key={idx} style={{ marginBottom: 2 }}>{text}</li>
        ))}
      </ul>
    </div>
  )
}
