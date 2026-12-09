/** 学员导入（v1.4.0）：下载空白模板 → 按模板填写 → 上传。整份文件原子：任意一行有错则一行都不导入，错误按行列出 */
import { useState } from 'react'
import { Alert, Button, Modal, Space, Table, Typography, Upload, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import type { UploadFile } from 'antd/es/upload/interface'
import { DownloadOutlined, InboxOutlined } from '@ant-design/icons'
import { studentApi } from '@/api/students'
import type { StudentImportResult, StudentImportRowIssue } from '@/types'

const { Text } = Typography

/** 模板列（权威是模板文件本身与其「填写说明」表，这里只用于页面提示） */
const TEMPLATE_HEADERS = ['姓名', '家长联系方式', '学习项目', '卡类型', '课时数量', '报名价格（元）', '到期时间', '课时类型', '所属教练', '备注']

const MAX_SIZE = 5 * 1024 * 1024

const issueColumns: ColumnsType<StudentImportRowIssue> = [
  { title: '行号', dataIndex: 'row', width: 70 },
  { title: '姓名', dataIndex: 'name', width: 100, render: (v?: string | null) => v || '-' },
  { title: '原因', dataIndex: 'reason' },
]

export default function StudentImportModal(props: { onCancel: () => void; onImported: () => void }) {
  const [file, setFile] = useState<File | null>(null)
  const [fileList, setFileList] = useState<UploadFile[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [downloading, setDownloading] = useState(false)
  const [result, setResult] = useState<StudentImportResult | null>(null)

  const doImport = async () => {
    if (!file) {
      message.warning('请先选择填写好的 Excel 文件')
      return
    }
    setSubmitting(true)
    try {
      const res = await studentApi.importStudents(file)
      setResult(res)
      if (res.errors.length === 0) props.onImported()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSubmitting(false)
    }
  }

  const downloadTemplate = async () => {
    setDownloading(true)
    try {
      await studentApi.importTemplate()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setDownloading(false)
    }
  }

  const failed = result !== null && result.errors.length > 0

  return (
    <Modal
      open
      title="导入学员"
      width={720}
      onCancel={props.onCancel}
      footer={
        // 出错或已完成时不再重复提交同一份文件：先「重新选择」
        <Space>
          <Button onClick={props.onCancel}>关闭</Button>
          {result === null && (
            <Button type="primary" loading={submitting} disabled={!file} onClick={doImport}>开始导入</Button>
          )}
        </Space>
      }
    >
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
        message="三步完成导入"
        description={
          <ol style={{ paddingLeft: 18, margin: 0 }}>
            <li>下载空白模板（xlsx），模板里列出了录入学员所需的全部类目；</li>
            <li>按「填写说明」表逐行填写学员，一名学员一行；</li>
            <li>回到这里选择文件并开始导入。</li>
          </ol>
        }
      />

      <Space direction="vertical" size={12} style={{ width: '100%' }}>
        <Space wrap>
          <Button icon={<DownloadOutlined />} loading={downloading} onClick={downloadTemplate}>下载空白模板</Button>
          <Text type="secondary">列：{TEMPLATE_HEADERS.join('、')}</Text>
        </Space>

        {result === null && (
          <>
            <Upload.Dragger
              accept=".xlsx"
              maxCount={1}
              fileList={fileList}
              beforeUpload={(f) => {
                // 只把文件留在前端，真正上传在点「开始导入」时
                if (f.size > MAX_SIZE) {
                  message.error('文件不能超过 5MB')
                  return Upload.LIST_IGNORE
                }
                setFile(f)
                return false
              }}
              onChange={({ fileList: next }) => setFileList(next)}
              onRemove={() => setFile(null)}
            >
              <p className="ant-upload-drag-icon"><InboxOutlined /></p>
              <p className="ant-upload-text">点击或拖拽填写好的模板到此处</p>
              <p className="ant-upload-hint">仅支持 .xlsx，一次导入一份文件，最多 1000 行</p>
            </Upload.Dragger>
            <Text type="secondary" style={{ fontSize: 12 }}>
              整份文件一起校验：只要有一行填写有误，本次不会导入任何学员，修正后重新上传即可。
              系统里已有「姓名 + 家长联系方式」都相同的在册学员会被跳过。
            </Text>
          </>
        )}

        {result && failed && (
          <>
            <Alert
              type="error"
              showIcon
              message={`共 ${result.total} 行，第 ${result.errors.map((e) => e.row).join('、')} 行填写有误`}
              description="本次未导入任何学员。请按下面的原因修正对应行后，关闭窗口重新上传。"
            />
            <Table
              rowKey={(r) => `${r.row}-${r.name ?? ''}`}
              size="small"
              columns={issueColumns}
              dataSource={result.errors}
              pagination={result.errors.length > 10 ? { pageSize: 10, size: 'small' } : false}
            />
          </>
        )}

        {result && !failed && (
          <>
            <Alert
              type="success"
              showIcon
              message={`成功导入 ${result.imported} 名学员`}
              description={
                result.skipped.length
                  ? `另有 ${result.skipped.length} 行被跳过：系统里已有姓名和家长联系方式都相同的在册学员。`
                  : undefined
              }
            />
            {result.skipped.length > 0 && (
              <Table
                rowKey={(r) => `${r.row}-${r.name ?? ''}`}
                size="small"
                columns={issueColumns}
                dataSource={result.skipped}
                pagination={result.skipped.length > 10 ? { pageSize: 10, size: 'small' } : false}
              />
            )}
            <Text type="secondary" style={{ fontSize: 12 }}>
              导入的学员已自动开通学员端账号（账号为姓名，重名自动加序号，初始密码 123）。
            </Text>
          </>
        )}
      </Space>
    </Modal>
  )
}
