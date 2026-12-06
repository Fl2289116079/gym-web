/** 数据导出（PRD FR-11 / 4.10）：三项导出，浏览器直接下载 */
import { useState } from 'react'
import { Button, Card, DatePicker, Flex, Radio, Space, Typography, message } from 'antd'
import dayjs, { Dayjs } from 'dayjs'
import { exportApi, type ExportFormat } from '@/api/system'
import { useIsMobile } from '@/utils/responsive'

const { Text, Title } = Typography

export default function Export() {
  // 默认导出 Excel；取值 xlsx/csv 即接口 format 参数与文件后缀（PRD 4.10 规则 1）
  const [format, setFormat] = useState<ExportFormat>('xlsx')
  const [start, setStart] = useState<Dayjs>(dayjs().add(-1, 'year'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const [busy, setBusy] = useState(false)
  // 手机窄屏收窄日期选择器（120px：360 宽的手机上起止日期加「至」也能排进一行，不会折成「至」孤悬行尾）
  const datePickerStyle = useIsMobile() ? { width: 120 } : undefined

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
        可将学员名单、消课记录导出为 Excel（默认）或 CSV（Excel 兼容），另有 Excel 综合报表，便于备份或上报（PRD 4.10）。
        CSV 采用 UTF-8 BOM 编码，Excel 直接打开不乱码。
      </Text>

      <Space direction="vertical" size={16} style={{ width: '100%', maxWidth: 640 }}>
        <Card size="small">
          <Title level={5}>学员名单（{format === 'csv' ? 'CSV' : 'Excel'}）</Title>
          <Text type="secondary">导出全部学员档案字段（含账号状态、所属教练）</Text>
          <div style={{ marginTop: 12 }}>
            <Radio.Group
              value={format}
              onChange={(e) => setFormat(e.target.value as ExportFormat)}
              options={[{ label: 'Excel', value: 'xlsx' }, { label: 'CSV', value: 'csv' }]}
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
          {/* 块级折行容器（Flex 而非 Space）：手机窄屏下起止日期分两行不撑破卡片，桌面下按钮仍另起一行 */}
          <Flex wrap gap={8} align="center" style={{ marginTop: 12 }}>
            <DatePicker style={datePickerStyle} value={start} onChange={(v) => v && setStart(v)} format="YYYY-MM-DD" />
            <span>至</span>
            <DatePicker style={datePickerStyle} value={end} onChange={(v) => v && setEnd(v)} format="YYYY-MM-DD" />
          </Flex>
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
        文件命名规则：学员名单_日期.xlsx、消课记录_起止日期.xlsx、综合报表_日期.xlsx（选 CSV 时后缀为 .csv）；导出权限：分管长/超管（PRD 4.10）
      </Text>
    </Card>
  )
}
