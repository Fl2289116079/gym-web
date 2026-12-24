/** 学员详情抽屉（PRD 4.3 学员详情）：基本信息 + 续费历史 + 消课历史 + 调整留痕 + 积分记录。
 *  v1.2.0：不限次卡（课时处显示「不限次」）、学员账号、消课历史带「消课数」且不限次学员只显示签到时间。
 *  v1.4.0：多名所属教练、未设置教练标蓝、该学员全部消课记录导出（xlsx）。
 *  v1.5.0：基本信息里显示「课程时间」（固定班级），可在这里改选班级；约课只是临时的，要长期换课在这里改 */
import { useEffect, useState } from 'react'
import { Button, Descriptions, Divider, Drawer, Modal, Select, Space, Spin, Table, Tag, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { DownloadOutlined } from '@ant-design/icons'
import { studentApi } from '@/api/students'
import { exportApi, scheduleApi } from '@/api/system'
import { classLabel } from '@/components/Timetable'
import { useAuthStore } from '@/stores/auth'
import { getAlerts, alertTags, useThreshold } from '@/utils/alert'
import { NO_COACH_COLOR, NO_COACH_LABEL, POINT_COLOR, hasNoCoach } from '@/utils/constants'
import { fmtDate, fmtDateTime, fmtMoney } from '@/utils/format'
import { SOURCE_LABEL, type AdjustLog, type Consumption, type Renewal, type ScheduleClass, type Student, type StudentClass } from '@/types'
import { useIsTouchDevice } from '@/utils/device'
import { modalWidth } from '@/utils/responsive'
import PointSection from './PointSection'

const { Text } = Typography

/** 消课记录导出仅管理侧开放（服务端同样拦截教练角色） */
function isManager(role?: string): boolean {
  return role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
}

export default function StudentDetailDrawer(props: { student: Student; onClose: () => void; onSaved: () => void }) {
  const { student } = props
  const manager = isManager(useAuthStore((s) => s.user?.role))
  // 触屏设备抽屉全屏展示（PRD V2.9 附录 C）：720px 固定宽在手机上会把大半内容顶出屏幕外
  const isTouch = useIsTouchDevice()
  const classModalWidth = modalWidth(520)
  const [exporting, setExporting] = useState(false)
  const [renewals, setRenewals] = useState<Renewal[]>([])
  const [consumptions, setConsumptions] = useState<Consumption[]>([])
  const [adjustLogs, setAdjustLogs] = useState<AdjustLog[]>([])
  const [loading, setLoading] = useState(false)
  // 积分余额单独持有：抽屉内调整积分后要立刻反映，而 props.student 是打开时的列表行快照
  const [pointCount, setPointCount] = useState(student.pointCount ?? 0)
  // 课程时间（固定班级）：改选后立刻在这里反映，不等列表刷新
  const [classes, setClasses] = useState<StudentClass[]>(student.classes ?? [])
  const [classEditOpen, setClassEditOpen] = useState(false)
  const [classOptions, setClassOptions] = useState<ScheduleClass[]>([])
  const [picking, setPicking] = useState<number[]>([])
  const [savingClasses, setSavingClasses] = useState(false)
  const threshold = useThreshold()

  const openClassEdit = () => {
    setPicking(classes.map((c) => c.classId))
    setClassEditOpen(true)
    scheduleApi.options().then(setClassOptions).catch(() => undefined)
  }

  const saveClasses = async () => {
    setSavingClasses(true)
    try {
      const next = await studentApi.setClasses(student.id, picking)
      setClasses(next)
      setClassEditOpen(false)
      message.success('课程时间已更新')
      props.onSaved()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSavingClasses(false)
    }
  }

  useEffect(() => {
    let alive = true
    setLoading(true)
    Promise.all([
      studentApi.renewals(student.id),
      studentApi.consumptions(student.id),
      studentApi.adjustLogs(student.id),
    ])
      .then(([r, c, a]) => {
        if (!alive) return
        setRenewals(r)
        setConsumptions(c)
        setAdjustLogs(a)
      })
      .catch(() => undefined)
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [student.id])

  const flags = getAlerts(student.lessonCount, student.expireDate, threshold, student.unlimited)
  const tags = alertTags(flags, student.lessonCount, student.unlimited)
  const totalRenewPrice = renewals.reduce((s, r) => s + Number(r.price ?? 0), 0)
  const totalRenewLessons = renewals.reduce((s, r) => s + Number(r.lessonCount ?? 0), 0)

  /** 该学员的全部消课记录导出为 xlsx（不受下方「最近 20 条」限制） */
  const exportAll = async () => {
    setExporting(true)
    try {
      await exportApi.consumptions({ studentId: student.id }, `消课记录_${student.name}_全部.xlsx`)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setExporting(false)
    }
  }

  const renewColumns: ColumnsType<Renewal> = [
    { title: '续费时间', dataIndex: 'renewTime', width: 150, render: fmtDateTime },
    { title: '续费价格', dataIndex: 'price', width: 100, render: (v: number) => fmtMoney(Number(v)) },
    {
      // 续费时支持切换限次/不限次（v1.3.0）：优先看该笔记录自身的 unlimited 标记
      title: '续费课时', dataIndex: 'lessonCount', width: 110,
      render: (v: number, r) => {
        const isUnlim = r.unlimited === true || (r.unlimited == null && student.unlimited && v === 0)
        return isUnlim ? <Tag color="purple">不限次续期</Tag> : `+${v} 课时`
      },
    },
    { title: '新到期时间', dataIndex: 'expireDate', width: 110, render: (v: string | null) => (v ? fmtDate(v) : '-') },
    { title: '操作人', dataIndex: 'operatorName', width: 90 },
    // 触屏全屏抽屉内容宽仍只有一屏，备注列省略，减少内嵌表格的横向滚动
    ...(!isTouch ? [{ title: '备注', dataIndex: 'remark', ellipsis: true } as ColumnsType<Renewal>[number]] : []),
  ]

  const consumeColumns: ColumnsType<Consumption> = [
    { title: '消课时间', dataIndex: 'consumeTime', width: 150, render: fmtDateTime },
    {
      // 不限次学员的记录只体现签到时间，课时相关列留空（PRD 4.7.1）
      title: '前课时', dataIndex: 'beforeCount', width: 70,
      render: (v: number, r) => (r.unlimited ? '—' : v),
    },
    {
      title: '后课时', dataIndex: 'afterCount', width: 70,
      render: (v: number, r) => (r.unlimited ? '—' : v),
    },
    {
      title: '消课数', dataIndex: 'lessonCount', width: 70,
      render: (v: number | undefined, r) => (r.unlimited ? '—' : v ?? 1),
    },
    { title: '课时类型', dataIndex: 'lessonType', width: 90 },
    { title: '项目', dataIndex: 'project', width: 85 },
    { title: '教练', dataIndex: 'coachName', width: 85, render: (v: string | null) => v ?? '-' },
    { title: '来源', dataIndex: 'source', width: 85, render: (v: Consumption['source']) => SOURCE_LABEL[v] ?? v },
  ]

  const adjustColumns: ColumnsType<AdjustLog> = [
    { title: '时间', dataIndex: 'createdAt', width: 150, render: fmtDateTime },
    { title: '调整量', dataIndex: 'delta', width: 80, render: (v: number) => <Text type={v > 0 ? 'success' : 'danger'}>{v > 0 ? `+${v}` : v}</Text> },
    { title: '前→后', key: 'ba', width: 90, render: (_, r) => `${r.beforeCount} → ${r.afterCount}` },
    { title: '原因', dataIndex: 'reason', ellipsis: true },
    { title: '操作人', dataIndex: 'operatorName', width: 90 },
  ]

  return (
    <Drawer
      open
      width={isTouch ? '100%' : 720}
      title={`学员详情 - ${student.name}`}
      onClose={props.onClose}
      destroyOnClose
    >
      <Spin spinning={loading}>
        <Descriptions
          bordered
          size="small"
          // 手机窄屏单列，桌面一律两列。注意 antd 会把 column 对象先并进默认列数表（xxl/xl/lg/md=3）再按
          // 命中断点取值——只写 { xs:1, sm:2 } 时 lg 以上命中默认的 3 列，720px 抽屉里三对标签挤成
          // 一字一行（v2.2.2 修复）；≥sm 每档都要显式给 2
          column={{ xs: 1, sm: 2, md: 2, lg: 2, xl: 2, xxl: 2 }}
          title="基本信息"
          items={[
            { key: 'name', label: '姓名', children: student.name },
            { key: 'phone', label: '家长电话', children: student.parentPhone },
            { key: 'cardNo', label: '学员卡号', children: student.cardNo || '-' },
            { key: 'gender', label: '性别', children: student.gender || '-' },
            // v1.6.0 起可为空：导入的历史学员留空，等续费或编辑档案时补
            { key: 'project', label: '学习项目', children: student.project || '-' },
            {
              key: 'card', label: '卡类型',
              children: student.unlimited ? <Tag color="purple">不限次卡（半年卡）</Tag> : '课时卡',
            },
            {
              // 不限次学员课时处只看到期时间，不显示课时数字
              key: 'lessonCount', label: '剩余课时',
              children: student.unlimited ? <Text type="secondary">不限次</Text> : <Text strong>{student.lessonCount} 课时</Text>,
            },
            { key: 'points', label: '积分余额', children: <Text strong style={{ color: POINT_COLOR }}>{pointCount} 分</Text> },
            { key: 'expire', label: '到期时间', children: fmtDate(student.expireDate) },
            { key: 'price', label: '报名价格', children: fmtMoney(student.registrationPrice) },
            { key: 'type', label: '课时类型', children: student.lessonType || '-' },
            {
              key: 'coach', label: '所属教练',
              children: hasNoCoach(student)
                ? <Text style={{ color: NO_COACH_COLOR }}>{NO_COACH_LABEL}</Text>
                : student.coachName ?? '-',
            },
            {
              key: 'account', label: '学员账号',
              children: student.accountStatus == null
                ? '未开通'
                : `${student.accountName ?? ''}（${student.accountStatus === 1 ? '启用' : '停用'}）`,
            },
            {
              key: 'classes', label: '课程时间',
              children: (
                <Space size={[4, 4]} wrap>
                  {classes.length === 0 ? (
                    <Text type="secondary">未选班</Text>
                  ) : (
                    classes.map((c) => (
                      <Tag key={String(c.classId)} color={c.status === 1 ? 'blue' : 'default'}>
                        {classLabel(c)}{c.status === 1 ? '' : '（已停用）'}
                      </Tag>
                    ))
                  )}
                  <Button size="small" type="link" style={{ padding: 0 }} onClick={openClassEdit}>修改</Button>
                </Space>
              ),
            },
            { key: 'created', label: '报名时间', children: fmtDateTime(student.createdAt) },
            { key: 'alert', label: '预警状态', children: tags.length ? tags.map((t) => <Tag key={t} color="orange">{t}</Tag>) : '正常' },
            { key: 'remark', label: '备注', children: student.remark || '-' },
          ]}
        />

        <Divider orientation="left">续费历史</Divider>
        {renewals.length === 0 ? (
          <Text type="secondary">暂无续费记录</Text>
        ) : (
          <>
            <Table rowKey="id" size="small" columns={renewColumns} dataSource={renewals} pagination={false} scroll={{ x: 660 }} />
            <Text type="secondary" style={{ marginTop: 4, display: 'inline-block' }}>
              共续费 {renewals.length} 次 ｜ 累计 {fmtMoney(totalRenewPrice)}
              {/* 不限次学员的续费不涉及课时，不展示课时小结 */}
              {student.unlimited ? '' : ` ｜ 累计 +${totalRenewLessons} 课时`}
            </Text>
          </>
        )}

        <Divider orientation="left">
          <Space>
            <span>消课历史（最近 20 条）</span>
            {manager && (
              <Button size="small" icon={<DownloadOutlined />} loading={exporting} onClick={exportAll}>导出全部消课记录</Button>
            )}
          </Space>
        </Divider>
        <Table
          rowKey="id"
          size="small"
          columns={consumeColumns}
          dataSource={consumptions.slice(0, 20)}
          pagination={false}
          locale={{ emptyText: '暂无消课记录' }}
          scroll={{ x: 700 }}
        />

        {adjustLogs.length > 0 && (
          <>
            <Divider orientation="left">课时调整留痕</Divider>
            <Table rowKey="id" size="small" columns={adjustColumns} dataSource={adjustLogs} pagination={false} scroll={{ x: 600 }} />
          </>
        )}

        <Modal
          open={classEditOpen}
          title={`修改课程时间 - ${student.name}`}
          width={classModalWidth}
          onCancel={() => setClassEditOpen(false)}
          onOk={saveClasses}
          confirmLoading={savingClasses}
          okText="保存"
          destroyOnClose
        >
          <Select
            mode="multiple"
            style={{ width: '100%' }}
            placeholder="请选择班级"
            maxTagCount="responsive"
            optionFilterProp="label"
            value={picking}
            onChange={setPicking}
            options={classOptions.map((c) => ({ label: classLabel(c), value: c.classId }))}
          />
          <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 8 }}>
            这是每周固定上的班级，长期有效；学员端约课只临时改当次课程，不影响这里。
          </Text>
        </Modal>

        <Divider orientation="left" plain>积分记录</Divider>
        <PointSection
          student={student}
          pointCount={pointCount}
          onAdded={(after) => {
            setPointCount(after)
            // 列表里的「积分」列同步刷新
            props.onSaved()
          }}
        />
      </Spin>
    </Drawer>
  )
}
