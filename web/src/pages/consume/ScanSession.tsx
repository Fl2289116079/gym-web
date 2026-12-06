/** 课堂签到（PRD FR-08 / 4.7.2）：发起会话 → 二维码 → 实时名单 → 课末补消 */
import { useEffect, useState } from 'react'
import {
  Alert, Button, Card, Col, Modal, QRCode as AntQR, Row, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs from 'dayjs'
import { sessionApi } from '@/api/system'
import { consumptionApi, studentApi } from '@/api/students'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import type { LessonSession, Student } from '@/types'

const { Text } = Typography

export default function ScanSession() {
  const dict = useDictStore()
  const isMobile = useIsMobile()
  const [project, setProject] = useState<string | undefined>()
  const [session, setSession] = useState<LessonSession | null>(null)
  const [starting, setStarting] = useState(false)
  const [students, setStudents] = useState<Student[]>([])
  const [makeupOpen, setMakeupOpen] = useState(false)

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
  }, [dict])

  /** 实时名单轮询（PRD 4.7.2 规则 5：教练端自动刷新） */
  useEffect(() => {
    if (!session) return
    const timer = setInterval(() => {
      sessionApi.detail(session.token).then(setSession).catch(() => undefined)
    }, 10_000)
    return () => clearInterval(timer)
  }, [session])

  const startSession = async () => {
    setStarting(true)
    try {
      const s = await sessionApi.create(project ?? '')
      setSession(s)
      message.success(`课堂签到已开始，二维码有效期至 ${dayjs(s.expireAt).format('HH:mm')}（默认 60 分钟，PRD 4.7.2）`)
      const list = await studentApi.list({ project: project || undefined, pageNum: 1, pageSize: 300 })
      setStudents(list.list)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setStarting(false)
    }
  }

  /** 课末补消：对未到场学员手工补消（PRD 4.7.2 规则 5） */
  const makeupConsume = async (ids: number[]) => {
    if (ids.length === 0) {
      message.info('请勾选未到场需要补消的学员')
      return
    }
    try {
      const results = await consumptionApi.batchConsume(ids)
      message.success(`已补消 ${results.length} 人`)
      setMakeupOpen(false)
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 未到场学员 = 项目内学员 - 已签到学员 */
  const makeupList = session
    ? students.filter((s) => !session.checkedIn.some((c) => c.studentId === s.id))
    : []

  const checkedColumns: ColumnsType<LessonSession['checkedIn'][number]> = [
    { title: '学员', dataIndex: 'studentName', width: 110 },
    { title: '签到时间', dataIndex: 'consumeTime', width: 160, render: fmtDateTime },
    { title: '签到后课时', dataIndex: 'afterCount', width: 100 },
  ]

  return (
    <Card title="课堂签到（扫码消课）">
      {!session ? (
        <Space direction="vertical" size={16} style={{ width: '100%', maxWidth: 480 }}>
          <Text type="secondary">
            教练上课前发起课堂签到，生成当节课二维码；学员到店扫码确认，自动扣减 1 课时（PRD 4.7.2）。
          </Text>
          {/* wrap：手机窄屏下下拉框与按钮分两行，不撑破卡片 */}
          <Space wrap>
            <Select
              style={{ width: 160 }}
              placeholder="选择项目（可空=全部）"
              allowClear
              value={project}
              onChange={setProject}
              options={dict.projects.map((p) => ({ label: p.label, value: p.label }))}
            />
            <Button type="primary" loading={starting} onClick={startSession}>
              开始上课，生成签到二维码
            </Button>
          </Space>
        </Space>
      ) : (
        <Row gutter={24}>
          <Col xs={24} md={10}>
            <Card size="small" title="签到二维码">
              <div style={{ textAlign: 'center' }}>
                {/* 二维码内容 = H5 签到链接（含会话 token），学员手机扫码打开 */}
                <AntQR
                  value={`${window.location.origin}/h5/checkin/${session.token}`}
                  size={220}
                  iconSize={28}
                  style={{ margin: '8px auto' }}
                />
                <div style={{ fontSize: 12, color: '#86868B' }}>
                  学员扫码 → H5 确认签到 → 自动消 1 课时
                </div>
                <Tag color="blue" style={{ marginTop: 8 }}>
                  {session.project === '' ? '全部项目' : session.project} ｜ 发起教练：{session.coachName}
                </Tag>
                <div style={{ fontSize: 12, color: '#86868B', marginTop: 4 }}>
                  有效期至 {dayjs(session.expireAt).format('HH:mm')}
                </div>
                <Space style={{ marginTop: 12 }}>
                  <Button icon={<ReloadOutlined />} onClick={() => sessionApi.detail(session.token).then(setSession)}>刷新名单</Button>
                  <Button danger onClick={() => setSession(null)}>结束课堂</Button>
                </Space>
              </div>
            </Card>
          </Col>
          <Col xs={24} md={14}>
            <Card
              size="small"
              title={`已签到名单（${session.checkedIn.length} 人）`}
              extra={<Button size="small" onClick={() => setMakeupOpen(true)}>课末补消</Button>}
            >
              <Table
                rowKey="studentId"
                size="small"
                columns={checkedColumns}
                dataSource={session.checkedIn}
                pagination={false}
                locale={{ emptyText: '暂无人签到，学员扫码后此处实时更新（10 秒轮询）' }}
                scroll={isMobile ? { x: 380, y: 300 } : { y: 300 }}
              />
              <Alert
                style={{ marginTop: 12 }}
                type="info"
                message="同一学员同一课堂只能签到一次（幂等防重复扣课时）；未开通账号学员可在 H5 页手机号验证签到"
              />
            </Card>
          </Col>
        </Row>
      )}

      <Modal
        open={makeupOpen}
        title={`课末补消 - 未到场学员（${makeupList.length} 人）`}
        onCancel={() => setMakeupOpen(false)}
        width={560}
        footer={[
          <Button key="cancel" onClick={() => setMakeupOpen(false)}>取消</Button>,
          <Button key="ok" type="primary" onClick={() => makeupConsume(makeupSelection)}>补消选中</Button>,
        ]}
      >
        <Table
          rowKey="id"
          size="small"
          dataSource={makeupList}
          columns={[
            { title: '姓名', dataIndex: 'name' },
            { title: '项目', dataIndex: 'project' },
            { title: '剩余课时', dataIndex: 'lessonCount' },
          ]}
          pagination={{ pageSize: 8 }}
          rowSelection={{ selectedRowKeys: makeupSelection, onChange: (keys) => setMakeupSelection(keys as number[]) }}
        />
      </Modal>
    </Card>
  )
}

/** 补消勾选状态 */
let makeupSelection: number[] = []
const setMakeupSelection = (keys: number[]) => { makeupSelection = keys }
