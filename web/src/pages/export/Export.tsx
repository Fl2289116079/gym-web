/** 数据导出（PRD FR-11 / 4.10）：三项导出，浏览器直接下载 */
import { useState } from 'react'
import { Button, Card, DatePicker, Radio, Space, Typography, message } from 'antd'
import dayjs, { Dayjs } from 'dayjs'
import { exportApi } from '@/api/system'

const { Text, Title } = Typography

export default function Export() {
  const [format, setFormat] = useState<'csv' | 'excel'>('csv')
  const [start, setStart] = useState<Dayjs>(dayjs().add(-1, 'year'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const [busy, setBusy] = useState(false)

  const guard = async (fn: () => Promise<void>) => {
    setBusy(true)
    try {
      await fn()
      message.success('导出已开始下载')
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card title="数据导出与备份">
      <Text type="secondary" style={{ display: 'block', marginBottom: 20 }}>
        可将学员名单、消课记录导出为 CSV（Excel 兼容）或 Excel 综合报表，便于备份或上报（PRD 4.10）。
        CSV 采用 UTF-8 BOM 编码，Excel 直接打开不乱码。
      </Text>

      <Space direction="vertical" size={16} style={{ width: '100%', maxWidth: 640 }}>
        <Card size="small">
          <Title level={5}>学员名单（{format === 'csv' ? 'CSV' : 'Excel'}）</Title>
          <Text type="secondary">导出全部学员档案字段（含账号状态、所属教练）</Text>
          <div style={{ marginTop: 12 }}>
            <Radio.Group
              value={format}
              onChange={(e) => setFormat(e.target.value as 'csv' | 'excel')}
              options={[{ label: 'CSV', value: 'csv' }, { label: 'Excel', value: 'excel' }]}
            />
          </div>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.students(format))}
          >
            导出学员名单
          </Button>
        </Card>

        <Card size="small">
          <Title level={5}>消课记录（{format === 'csv' ? 'CSV' : 'Excel'}）</Title>
          <Text type="secondary">按日期区间导出消课明细（默认最近 1 年，对齐单机版）</Text>
          <div style={{ marginTop: 12 }}>
            <DatePicker value={start} onChange={(v) => v && setStart(v)} format="YYYY-MM-DD" />
            <span style={{ margin: '0 8px' }}>至</span>
            <DatePicker value={end} onChange={(v) => v && setEnd(v)} format="YYYY-MM-DD" />
          </div>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.records(format, start.format('YYYY-MM-DD'), end.format('YYYY-MM-DD')))}
          >
            导出消课记录
          </Button>
        </Card>

        <Card size="small">
          <Title level={5}>综合报表（Excel，双 Sheet）</Title>
          <Text type="secondary">Sheet1 学员名单 + Sheet2 消课记录，默认最近 1 年（对齐单机版 ExportTab）</Text>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.report())}
          >
            导出综合报表
          </Button>
        </Card>
      </Space>

      <Text type="secondary" style={{ display: 'block', marginTop: 16 }}>
        文件命名规则：学员名单_日期.csv、消课记录_起止日期.csv、综合报表_日期.xlsx；导出权限：分管长/超管（PRD 4.10）
      </Text>
    </Card>
  )
}
