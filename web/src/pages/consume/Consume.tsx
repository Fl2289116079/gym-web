/** 批量消课工作台（PRD FR-07 / 4.7.1）：左右布局对齐单机版 ConsumeTab
 * 左侧学员多选列表 + 右侧选中清单 + 确认弹窗（含当日重复提示、每人「本次消课数」）+ 结果反馈 + 今日统计。
 * v1.2.0：确认弹窗里每名学员姓名后可选择本次消几节课（缺省 1）；不限次学员照常签到、不扣课时 */
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Alert, Button, Card, Col, Input, InputNumber, List, Modal, Row, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { ReloadOutlined } from '@ant-design/icons'
import { consumptionApi, studentApi } from '@/api/students'
import { useDictStore } from '@/stores/dict'
import { getAlerts, alertTags, alertRowStyle, lessonLabel, useThreshold } from '@/utils/alert'
import { NO_COACH_COLOR, hasNoCoach } from '@/utils/constants'
import { fmtDate } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import type { ConsumeItem, ConsumePrecheckItem, ConsumeResult, Student } from '@/types'

const { Text } = Typography

export default function Consume() {
  const dict = useDictStore()
  const isMobile = useIsMobile()
  const threshold = useThreshold()
  const [students, setStudents] = useState<Student[]>([])
  const [selected, setSelected] = useState<Student[]>([])
  const [todayCount, setTodayCount] = useState(0)
  const [loading, setLoading] = useState(false)
  const [project, setProject] = useState<string>('')
  const [keyword, setKeyword] = useState('')
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [precheck, setPrecheck] = useState<ConsumePrecheckItem[]>([])
  /** 确认弹窗里每名学员的本次消课数（学员 ID → 节数），默认 1 */
  const [counts, setCounts] = useState<Record<number, number>>({})
  const [consuming, setConsuming] = useState(false)
  const [result, setResult] = useState<ConsumeResult[] | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const [list, today] = await Promise.all([
        studentApi.listAll({ project: project || undefined, keyword: keyword || undefined }),
        consumptionApi.today(),
      ])
      setStudents(list)
      setTodayCount(today)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [project, keyword])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
  }, [dict])

  useEffect(() => {
    load()
  }, [load])

  /** 预检：课时 0 学员硬性拦截（PRD 4.7.1 规则 5）。不限次学员没有课时余额，不在此列 */
  const zeroLesson = useMemo(() => selected.filter((s) => !s.unlimited && s.lessonCount <= 0), [selected])
  /** 选中清单里要扣课时的节数：不限次学员只签到（确认弹窗里还可逐人调整） */
  const plannedLessons = useMemo(() => selected.filter((s) => !s.unlimited).length, [selected])

  const openConfirm = async () => {
    if (selected.length === 0) {
      message.info('请先选择学员')
      return
    }
    if (zeroLesson.length > 0) {
      // 整批拦截：明确提示课时不足学员名单（PRD 6.5.1）
      Modal.warning({
        title: '无法消课',
        content: (
          <div>
            <p>以下学员剩余课时为 0，请先续费或取消勾选：</p>
            <Text type="danger">{zeroLesson.map((s) => s.name).join('、')}</Text>
          </div>
        ),
      })
      return
    }
    try {
      // 当日重复消课提示数据（PRD 4.7.1 规则 4）
      const data = await consumptionApi.precheck(selected.map((s) => s.id))
      setPrecheck(data)
      setCounts(Object.fromEntries(data.filter((p) => !p.unlimited).map((p) => [p.studentId, 1])))
      setConfirmOpen(true)
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 确认弹窗合计：要扣的课时数（不限次学员不计） */
  const totalLessons = precheck.reduce((sum, p) => sum + (p.unlimited ? 0 : counts[p.studentId] ?? 1), 0)

  const doConsume = async () => {
    // 逐人校验本次消课数：须为 1–剩余课时 的整数
    for (const p of precheck) {
      if (p.unlimited) continue
      const n = counts[p.studentId] ?? 1
      if (!Number.isInteger(n) || n < 1) {
        message.error(`请填写「${p.name}」的本次消课数（至少 1 节）`)
        return
      }
      if (n > p.lessonCount) {
        message.error(`「${p.name}」本次消 ${n} 节超过剩余课时（${p.lessonCount}），请先续费或减少节数`)
        return
      }
    }
    setConsuming(true)
    try {
      const items: ConsumeItem[] = precheck.map((p) => ({ studentId: p.studentId, count: p.unlimited ? 1 : counts[p.studentId] ?? 1 }))
      const results = await consumptionApi.batchConsume(items)
      setResult(results)
      setConfirmOpen(false)
      const consumed = results.reduce((sum, r) => sum + (r.count ?? 0), 0)
      message.success(consumed > 0 ? `本次共消 ${consumed} 节课` : '签到成功')
      setSelected([])
      load()
    } catch {
      /* 事务整批回滚时拦截器已提示（PRD 6.5.1：任一失败全部回滚） */
    } finally {
      setConsuming(false)
    }
  }

  const columns: ColumnsType<Student> = [
    {
      // 教练账号被删除后释放出来的学员没有所属教练，姓名标蓝色（v1.4.0）
      title: '姓名', dataIndex: 'name', width: 100,
      render: (v: string, r) => <Text strong style={hasNoCoach(r) ? { color: NO_COACH_COLOR } : undefined}>{v}</Text>,
    },
    { title: '项目', dataIndex: 'project', width: 100 },
    {
      title: '剩余课时', dataIndex: 'lessonCount', width: 85,
      render: (v: number, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : <Text strong>{v}</Text>),
    },
    { title: '到期时间', dataIndex: 'expireDate', width: 105, render: fmtDate },
    {
      title: '预警', key: 'alert', width: 150,
      render: (_, r) => {
        const flags = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
        return alertTags(flags, r.lessonCount, r.unlimited)
          .map((t) => <Tag key={t} color={t === '[已到期]' ? 'red' : 'orange'}>{t.replace(/[[\]]/g, '')}</Tag>) || '-'
      },
    },
  ]

  return (
    <div style={isMobile ? { paddingBottom: 64 } : undefined}>
      <Row gutter={16}>
        {/* 左侧：学员列表（多选），对齐单机版左区 */}
        <Col xs={24} lg={14}>
          <PageCard
            title="学员列表"
            tools={
              <>
                <Select
                  size="small"
                  style={{ width: 110 }}
                  placeholder="项目"
                  allowClear
                  value={project || undefined}
                  onChange={(v) => { setProject(v ?? ''); setSelected([]) }}
                  options={[{ label: '全部', value: '' }, ...dict.projects.map((p) => ({ label: p.label, value: p.label }))]}
                />
                <Input.Search
                  size="small"
                  style={{ width: 150 }}
                  placeholder="姓名/电话"
                  allowClear
                  onSearch={(v) => { setKeyword(v); setSelected([]) }}
                />
                <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
              </>
            }
            styles={{ body: { padding: 0 } }}
          >
            <Table
              rowKey="id"
              size="small"
              loading={loading}
              columns={columns}
              dataSource={students}
              pagination={{ pageSize: 15, showTotal: (t) => `共 ${t} 人` }}
              rowSelection={{
                selectedRowKeys: selected.map((s) => s.id),
                onChange: (_, rows) => setSelected(rows),
              }}
              onRow={(r) => ({
                style: alertRowStyle(getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited), r.lessonCount, r.unlimited),
              })}
              scroll={isMobile ? { x: 560 } : undefined}
            />
            <Space style={{ padding: 8 }}>
              {/* 全选只勾选可消课的学员：不限次学员与课时 > 0 的学员 */}
              <Button size="small" type="text" onClick={() => setSelected(students.filter((s) => s.unlimited || s.lessonCount > 0))}>全选</Button>
              <Button
                size="small"
                type="text"
                onClick={() => setSelected(students.filter((s) => !selected.some((x) => x.id === s.id)))}
              >
                反选
              </Button>
              <Text type="secondary" style={{ fontSize: 12 }}>多选批量消课</Text>
            </Space>
          </PageCard>
        </Col>

        {/* 右侧：选中清单 + 操作说明 + 今日统计（对齐单机版右区） */}
        <Col xs={24} lg={10}>
          <Card
            title="选中清单"
            extra={
              selected.length
                ? <Text type="secondary">共 {selected.length} 人，将消 {plannedLessons} 节课{plannedLessons !== selected.length ? '（含不限次签到）' : ''}</Text>
                : undefined
            }
          >
            {selected.length === 0 ? (
              <Text type="secondary">（未选中任何学员）</Text>
            ) : (
              <List
                size="small"
                dataSource={selected}
                style={{ maxHeight: 360, overflow: 'auto' }}
                renderItem={(s) => {
                  const flags = getAlerts(s.lessonCount, s.expireDate, threshold, s.unlimited)
                  return (
                    <List.Item>
                      <Text>• {s.name}</Text>
                      <Text> 剩余 {lessonLabel(s)} 课时 </Text>
                      <Text>{alertTags(flags, s.lessonCount, s.unlimited).join(' ')}</Text>
                    </List.Item>
                  )
                }}
              />
            )}
            <div style={{ marginTop: 16 }}>
              <Text type="secondary" style={{ fontSize: 12 }}>
                • 勾选学员后点「批量消课」，可在确认弹窗里逐人选择本次消几节课<br />
                • 不限次学员同样可以签到（只记出勤、不扣课时，照常获得积分）<br />
                • 每天第一次消课的学员自动获得上课积分<br />
                • 当日重复消课时将给出二次确认提示
              </Text>
            </div>
            <Alert
              type="warning"
              showIcon
              style={{ marginTop: 12 }}
              message={`今日已消课：${todayCount} 人次`}
            />
            {/* 手机窄屏的「批量消课」按钮改为底部常驻操作条（见下方），这里不再重复 */}
            {!isMobile && (
              <Button
                type="primary"
                size="large"
                block
                style={{ marginTop: 16, height: 48, fontSize: 16, fontWeight: 600 }}
                onClick={openConfirm}
              >
                批量消课
              </Button>
            )}
          </Card>
        </Col>
      </Row>

      {/* 手机窄屏：选中清单排在整页学员列表下方，勾选学员后要滑过整页才够得着按钮 → 底部常驻操作条 */}
      {isMobile && selected.length > 0 && (
        <div
          style={{
            position: 'fixed',
            left: 0,
            right: 0,
            bottom: 0,
            zIndex: 10,
            padding: '8px 12px calc(8px + env(safe-area-inset-bottom))',
            background: '#fff',
            borderTop: '1px solid #f0f0f0',
            display: 'flex',
            alignItems: 'center',
            gap: 12,
          }}
        >
          <Text strong style={{ flex: 1 }}>已选 {selected.length} 人</Text>
          <Button type="primary" onClick={openConfirm}>批量消课</Button>
        </div>
      )}

      {/* 确认弹窗：名单摘要 + 每人本次消课数 + 当日重复提示（PRD 4.7.1 规则 3/4） */}
      <Modal
        open={confirmOpen}
        title="确认批量消课"
        okText={`确认消课（共 ${totalLessons} 节）`}
        cancelText="取消"
        confirmLoading={consuming}
        onOk={doConsume}
        onCancel={() => setConfirmOpen(false)}
      >
        <p>将一次性为以下 {precheck.length} 名学员签到消课（不限次学员只签到、不扣课时）：</p>
        <div style={{ maxHeight: 260, overflow: 'auto' }}>
          {precheck.map((p) => (
            <div key={p.studentId} style={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: 6, padding: '3px 0' }}>
              <Text>• {p.name}：</Text>
              {p.unlimited ? (
                <>
                  <Tag color="purple">不限次</Tag>
                  <Text type="secondary">仅签到</Text>
                </>
              ) : (
                <>
                  <Text>剩余 {p.lessonCount} 课时</Text>
                  <span style={{ marginLeft: 4 }}>本次消课</span>
                  <InputNumber
                    size="small"
                    min={1}
                    max={Math.max(p.lessonCount, 1)}
                    precision={0}
                    value={counts[p.studentId] ?? 1}
                    onChange={(v) => setCounts((c) => ({ ...c, [p.studentId]: v ?? 1 }))}
                    style={{ width: 76 }}
                  />
                  <Text>节</Text>
                </>
              )}
              {p.pointReward > 0 && <Tag color="gold" style={{ marginLeft: 4 }}>+{p.pointReward} 积分</Tag>}
              {/* 选了班的学员今天有课：下课后系统会自动签到扣课时，这里提示一下免得重复消课（v1.5.0） */}
              {p.scheduleToday && <Tag color="blue" style={{ marginLeft: 4 }}>今天 {p.scheduleToday} 下课后自动签到</Tag>}
              {p.todayCount > 0 && <Tag color="orange" style={{ marginLeft: 4 }}>今日已消课 {p.todayCount} 次</Tag>}
            </div>
          ))}
        </div>
        {precheck.some((p) => p.todayCount > 0) && (
          <Alert
            type="warning"
            style={{ marginTop: 12 }}
            message="部分学员今日已有消课记录，请确认是否为一天多课的实际情况"
          />
        )}
      </Modal>

      {/* 结果反馈：每人 前→后（PRD 4.7.1 规则 4） */}
      <Modal
        open={result !== null}
        title="消课成功"
        footer={[<Button key="ok" type="primary" onClick={() => setResult(null)}>知道了</Button>]}
      >
        <p>本次共消 {result?.reduce((sum, r) => sum + (r.count ?? 0), 0) ?? 0} 节课</p>
        {result?.map((r) => (
          <div key={r.studentId}>
            {/* 不限次学员：只签到、未扣课时 */}
            {r.unlimited
              ? <>• {r.name}：签到成功 <Tag color="purple">不限次</Tag></>
              : <>• {r.name}：消 {r.count} 节，剩余 {r.before} → {r.after} 课时</>}
            {r.pointDelta > 0 && <Tag color="gold" style={{ marginLeft: 8 }}>+{r.pointDelta} 积分</Tag>}
          </div>
        ))}
        {/* 每日上课积分：每自然日首次消课发放（PRD 4.13 规则 2） */}
        {result && result.some((r) => r.pointDelta > 0) && (
          <p style={{ marginTop: 8 }}>
            <Text type="secondary">
              今日首次消课的 {result.filter((r) => r.pointDelta > 0).length} 人已获得上课积分；当天再次消课不重复获得。
            </Text>
          </p>
        )}
      </Modal>
    </div>
  )
}
