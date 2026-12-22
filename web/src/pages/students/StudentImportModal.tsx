/** 学员导入（v1.6.0 重定义）：下载空白模板 → 按模板填写 → 上传。
 *  模板即旧单机版导出的学员表格式（学员姓名/手机号码必填，其余选填）；
 *  整份文件原子：任意一行有错则一行都不导入，错误按行列出；
 *  重复学员（姓名+手机号码）按覆盖更新处理：只更新文件里填了的字段。
 *  超管导入时须先选目标分馆；分馆长固定本馆。 */
import { modalWidth } from '@/utils/responsive'
import { useState } from 'react'
import { Alert, Button, Modal, Select, Space, Table, Typography, Upload, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import type { UploadFile } from 'antd/es/upload/interface'
import { DownloadOutlined, InboxOutlined } from '@ant-design/icons'
import { studentApi } from '@/api/students'
import type { Branch, StudentImportResult, StudentImportRowIssue } from '@/types'

const { Text } = Typography

/** 模板列（权威是模板文件本身与其「填写说明」表，这里只用于页面提示） */
const TEMPLATE_HEADERS = ['学员姓名', '手机号码', '学员卡号', '所属教练', '学员性别', '生日', '到期时间', '剩余课时', '备注', '报名时间']

const MAX_SIZE = 5 * 1024 * 1024

const issueColumns: ColumnsType<StudentImportRowIssue> = [
  { title: '行号', dataIndex: 'row', width: 70 },
  { title: '姓名', dataIndex: 'name', width: 100, render: (v?: string | null) => v || '-' },
  { title: '原因', dataIndex: 'reason' },
]

export default function StudentImportModal(props: {
  /** 超管导入用：可选的目标分馆（分馆长不传，固定本馆） */
  branches?: Branch[]
  onCancel: () => void
  onImported: () => void
}) {
  const [file, setFile] = useState<File | null>(null)
  const [fileList, setFileList] = useState<UploadFile[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [downloading, setDownloading] = useState(false)
  const [result, setResult] = useState<StudentImportResult | null>(null)
  // 超管必选目标分馆；分馆长不显示这个选择框
  const needBranch = (props.branches?.length ?? 0) > 0
  const [branchId, setBranchId] = useState<number | null>(null)

  const doImport = async () => {
    if (!file) {
      message.warning('请先选择填写好的 Excel 文件')
      return
    }
    if (needBranch && branchId == null) {
      message.warning('请先选择要导入的分馆')
      return
    }
    setSubmitting(true)
    try {
      const res = await studentApi.importStudents(file, branchId ?? undefined)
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
      width={modalWidth(720)}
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
            <li>下载空白模板（xlsx），模板就是旧系统导出的学员表格式，除姓名和手机号码外都选填；</li>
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

        {needBranch && result === null && (
          <Space>
            <Text type="secondary">导入到分馆：</Text>
            <Select
              style={{ width: 240 }}
              placeholder="请选择要导入的分馆"
              value={branchId}
              onChange={setBranchId}
              options={props.branches!.map((b) => ({ label: b.name, value: b.id }))}
            />
          </Space>
        )}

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
              系统里已有「姓名 + 手机号码」都相同的学员会被覆盖更新——只更新文件里填了的字段，空着的字段保留系统原值。
              所属教练暂不自动关联，导入后请在学员档案里手动选择。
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
              message={`成功导入 ${result.imported} 名学员${result.updated ? `，覆盖更新 ${result.updated} 名` : ''}`}
              description="导入的学员已自动开通学员端账号（账号为姓名，重名自动加序号，初始密码 123）。"
            />
            {result.updatedRows.length > 0 && (
              <>
                <Text type="secondary" style={{ fontSize: 12 }}>
                  以下行对应系统里已有的学员，已按文件内容覆盖更新（只更新了文件里填了的字段）：
                </Text>
                <Table
                  rowKey={(r) => `${r.row}-${r.name ?? ''}`}
                  size="small"
                  columns={issueColumns}
                  dataSource={result.updatedRows}
                  pagination={result.updatedRows.length > 10 ? { pageSize: 10, size: 'small' } : false}
                />
              </>
            )}
          </>
        )}
      </Space>
    </Modal>
  )
}
