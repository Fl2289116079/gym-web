/** 字典管理（PRD FR-14 / 4.12 规则 1）：项目与课时类型的增删改 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, Input, Modal, Popconfirm, Space, Switch, Table, Tabs, Tag, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { systemApi } from '@/api/system'
import { useDictStore } from '@/stores/dict'
import { useIsMobile } from '@/utils/responsive'
import type { DictItem } from '@/types'

const { Text } = Typography

export default function SystemDict() {
  const dict = useDictStore()
  const isMobile = useIsMobile()
  const [type, setType] = useState<'PROJECT' | 'LESSON_TYPE'>('PROJECT')
  const [rows, setRows] = useState<DictItem[]>([])
  const [loading, setLoading] = useState(false)
  const [addOpen, setAddOpen] = useState(false)
  const [label, setLabel] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await systemApi.dictList(type))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [type])

  useEffect(() => {
    load()
  }, [load])

  const addItem = async () => {
    const text = label.trim()
    if (!text) {
      message.warning('名称不能为空')
      return
    }
    try {
      await systemApi.dictCreate(type, text)
      message.success('字典项已新增（如"游泳"等新项目可自助配置，PRD 4.12）')
      setAddOpen(false)
      setLabel('')
      load()
      dict.load().catch(() => undefined)
    } catch {
      /* 拦截器已提示 */
    }
  }

  const toggleItem = async (item: DictItem, status: number) => {
    try {
      await systemApi.dictUpdate(item.id, item.label, item.sort, status)
      load()
      dict.load().catch(() => undefined)
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<DictItem> = [
    { title: '名称', dataIndex: 'label', width: 160 },
    { title: '排序', dataIndex: 'sort', width: 80 },
    {
      title: '状态', dataIndex: 'status', width: 100,
      render: (s: number) => (s === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">停用</Tag>),
    },
    {
      title: '操作', key: 'op', width: 120,
      render: (_, item) => (
        <Space size={4}>
          <Switch
            size="small"
            checked={item.status === 1}
            onChange={(v) => toggleItem(item, v ? 1 : 0)}
          />
          <Popconfirm
            title="停用后新表单不可选，历史数据不受影响"
            onConfirm={() => toggleItem(item, item.status === 1 ? 0 : 1)}
            disabled
          >
            <Button type="link" size="small" disabled>说明</Button>
          </Popconfirm>
        </Space>
      ),
    },
  ]

  return (
    <Card title="字典管理">
      <Tabs
        activeKey={type}
        onChange={(k) => setType(k as 'PROJECT' | 'LESSON_TYPE')}
        items={[
          {
            key: 'PROJECT',
            label: '学习项目',
            children: (
              <>
                <Space style={{ marginBottom: 12 }}>
                  <Button size="small" type="primary" icon={<PlusOutlined />} onClick={() => setAddOpen(true)}>新增项目</Button>
                  <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
                </Space>
                <Table rowKey="id" size="small" loading={loading} columns={columns} dataSource={rows} pagination={false} scroll={isMobile ? { x: 460 } : undefined} />
                <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
                  初始 10 项来自单机版（跆拳道、跳绳、中考体育、体适能、篮球、足球、羽毛球、舞蹈、美术、音乐，PRD 4.3）
                </Text>
              </>
            ),
          },
          {
            key: 'LESSON_TYPE',
            label: '课时类型',
            children: (
              <>
                <Space style={{ marginBottom: 12 }}>
                  <Button size="small" type="primary" icon={<PlusOutlined />} onClick={() => setAddOpen(true)}>新增课时类型</Button>
                  <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
                </Space>
                <Table rowKey="id" size="small" loading={loading} columns={columns} dataSource={rows} pagination={false} scroll={isMobile ? { x: 460 } : undefined} />
                <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
                  初始 2 项：1小时/次、1.5小时/次（PRD 4.3）
                </Text>
              </>
            ),
          },
        ]}
      />

      <Modal
        open={addOpen}
        title={type === 'PROJECT' ? '新增学习项目' : '新增课时类型'}
        onCancel={() => setAddOpen(false)}
        onOk={addItem}
        destroyOnClose
      >
        <Input
          value={label}
          onChange={(e) => setLabel(e.target.value)}
          placeholder={type === 'PROJECT' ? '如：游泳' : '如：2小时/次'}
          maxLength={20}
        />
      </Modal>
    </Card>
  )
}
