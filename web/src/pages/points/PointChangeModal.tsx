/** 调整积分对话框（PRD FR-15 / 4.13 规则 3，v1.2.0 起可增可减）：选择增加或扣减 + 数量，备注选填。
 *  v1.3.0：支持点击自定义快捷项快速填入增减方向、分值与备注；管理侧可直接进入快捷设置。
 *  学员详情抽屉与「积分」栏目共用 */
import { modalWidth } from '@/utils/responsive'
import { useEffect, useState } from 'react'
import { Alert, Button, Form, Input, InputNumber, Modal, Radio, Space, Tag, Typography, message } from 'antd'
import { pointsApi } from '@/api/system'
import { studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import type { PointAddResult, PointPreset } from '@/types'
import PointPresetModal from './PointPresetModal'

const { Text } = Typography

type Mode = 'add' | 'deduct'

interface PointChangeForm {
  mode: Mode
  points: number
  remark?: string
}

export default function PointChangeModal(props: {
  studentId: number
  studentName: string
  /** 当前积分余额 */
  current: number
  /** 已加载的快捷项（可选；未传入时弹窗自行拉取） */
  presets?: PointPreset[]
  onOpenPresetSettings?: () => void
  onCancel: () => void
  onSaved: (result: PointAddResult) => void
}) {
  const { studentId, studentName, current, onCancel, onSaved } = props
  const role = useAuthStore((s) => s.user?.role)
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const [form] = Form.useForm<PointChangeForm>()
  const [loading, setLoading] = useState(false)
  const [localPresets, setLocalPresets] = useState<PointPreset[]>(props.presets ?? [])
  const [presetModalOpen, setPresetModalOpen] = useState(false)
  const mode = Form.useWatch('mode', form) ?? 'add'

  const presets = props.presets ?? localPresets

  useEffect(() => {
    form.resetFields()
    form.setFieldsValue({ mode: 'add' })
  }, [studentId, form])

  useEffect(() => {
    if (props.presets) return
    pointsApi.presets().then(setLocalPresets).catch(() => undefined)
  }, [props.presets])

  const applyPresetToForm = (p: PointPreset) => {
    form.setFieldsValue({
      mode: p.delta >= 0 ? 'add' : 'deduct',
      points: Math.abs(p.delta),
      remark: p.name,
    })
  }

  const onFinish = async (values: PointChangeForm) => {
    const deduct = values.mode === 'deduct'
    setLoading(true)
    try {
      const remark = values.remark?.trim() ?? ''
      const saved = deduct
        ? await studentApi.deductPoints(studentId, values.points, remark)
        : await studentApi.addPoints(studentId, values.points, remark)
      message.success(`已为 ${saved.name} ${deduct ? '扣减' : '增加'} ${values.points} 积分，当前余额 ${saved.after}`)
      onSaved(saved)
    } catch {
      /* 拦截器已提示（含教练操作非所带学员的 403、余额不足） */
    } finally {
      setLoading(false)
    }
  }

  return (
    <>
      <Modal
        open
        title={`调整积分 - ${studentName}`}
        onCancel={onCancel}
        onOk={() => form.submit()}
        okText="确认"
        confirmLoading={loading}
        width={modalWidth(440)}
        destroyOnClose
      >
        <Alert type="info" style={{ marginBottom: 12 }} message={`${studentName} ｜ 当前积分 ${current}`} />

        {(presets.length > 0 || manager) && (
          <div style={{ marginBottom: 14 }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 6 }}>
              <Text type="secondary" style={{ fontSize: 12 }}>快捷填入：</Text>
              {manager && (
                <Button
                  type="link"
                  size="small"
                  style={{ padding: 0, height: 'auto', fontSize: 12 }}
                  onClick={() => (props.onOpenPresetSettings ? props.onOpenPresetSettings() : setPresetModalOpen(true))}
                >
                  自定义快捷设置
                </Button>
              )}
            </div>
            {presets.length > 0 ? (
              <Space size={6} wrap>
                {presets.map((p) => (
                  <Tag
                    key={p.id}
                    color={p.delta > 0 ? 'blue' : 'red'}
                    style={{ cursor: 'pointer', marginInlineEnd: 0 }}
                    onClick={() => applyPresetToForm(p)}
                  >
                    {p.name} {p.delta > 0 ? `+${p.delta}` : p.delta}
                  </Tag>
                ))}
              </Space>
            ) : (
              <Text type="secondary" style={{ fontSize: 12 }}>暂无快捷项，可点击右侧设置</Text>
            )}
          </div>
        )}

        <Form form={form} layout="vertical" onFinish={onFinish}>
          <Form.Item name="mode" label="调整方式" rules={[{ required: true }]}>
            <Radio.Group
              options={[
                { label: '增加', value: 'add' },
                { label: '扣减', value: 'deduct' },
              ]}
            />
          </Form.Item>
          <Form.Item
            name="points" label={mode === 'deduct' ? '扣减积分' : '增加积分'}
            extra={
              mode === 'deduct'
                ? '扣减后余额不能为负数；每次调整都会记入积分记录'
                : '每次增加都会记入积分记录'
            }
            rules={[
              { required: true, message: '请输入积分数量' },
              { type: 'integer', min: 1, max: mode === 'deduct' ? current : 100000, message: '积分数量超出范围' },
            ]}
          >
            <InputNumber style={{ width: '100%' }} min={1} max={mode === 'deduct' ? current : 100000} precision={0} placeholder="如 50" />
          </Form.Item>
          <Form.Item name="remark" label="备注" extra="选填，如：比赛获奖、兑换礼品">
            <Input.TextArea rows={2} maxLength={100} placeholder="选填" />
          </Form.Item>
        </Form>
      </Modal>

      {manager && !props.onOpenPresetSettings && (
        <PointPresetModal
          open={presetModalOpen}
          presets={localPresets}
          onClose={() => setPresetModalOpen(false)}
          onChanged={() => pointsApi.presets().then(setLocalPresets).catch(() => undefined)}
        />
      )}
    </>
  )
}
