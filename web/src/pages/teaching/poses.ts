/** 教学演示（FR-20）：预设跆拳道动作库。
 *  数值 = 各关节在 rest 姿势上叠加的「骨骼局部欧拉角（度）」，经浏览器视觉迭代校准；
 *  关节名与轴向见 rig.ts（骨骼局部 +Y 沿骨骼方向）。全身 0 缺省 = 标准站姿 */

export interface PosePreset {
  key: string
  label: string
  joints: Record<string, [number, number, number]>
}

export const POSE_PRESETS: PosePreset[] = [
  {
    key: 'attention',
    label: '并步准备',
    joints: {
      arm_joint_L_1: [0, 0, 78],
      arm_joint_R_1: [0, 0, -78],
      arm_joint_L_2: [0, 0, 6],
      arm_joint_R_2: [0, 0, -6],
    },
  },
  {
    key: 'horse-punch',
    label: '马步冲拳',
    joints: {
      leg_joint_L_1: [-55, 0, 28],
      leg_joint_R_1: [-55, 0, -28],
      leg_joint_L_2: [0, 0, 62],
      leg_joint_R_2: [0, 0, -62],
      torso_joint_1: [-12, 0, 0],
      arm_joint_R_1: [0, 0, -95],
      arm_joint_R_2: [0, 0, -6],
      arm_joint_L_1: [0, 0, 45],
      arm_joint_L_2: [0, 0, 115],
    },
  },
  {
    key: 'front-kick',
    label: '前踢',
    joints: {
      leg_joint_R_1: [-88, 0, 0],
      leg_joint_R_2: [4, 0, 0],
      leg_joint_R_3: [22, 0, 0],
      leg_joint_L_1: [-8, 0, 4],
      leg_joint_L_2: [0, 0, -18],
      arm_joint_L_1: [0, 0, 42],
      arm_joint_R_1: [0, 0, -48],
      arm_joint_L_2: [0, 0, 92],
      arm_joint_R_2: [0, 0, -88],
    },
  },
  {
    key: 'round-kick',
    label: '横踢',
    joints: {
      leg_joint_R_1: [-65, 0, -50],
      leg_joint_R_2: [0, 0, -75],
      leg_joint_L_1: [-5, 0, 10],
      torso_joint_1: [0, -28, 0],
      torso_joint_2: [0, -10, 0],
      arm_joint_L_1: [0, 0, 40],
      arm_joint_R_1: [0, 0, -30],
      arm_joint_L_2: [0, 0, 95],
      arm_joint_R_2: [0, 0, -70],
    },
  },
  {
    key: 'axe-kick',
    label: '下劈',
    joints: {
      leg_joint_R_1: [148, 0, 0],
      leg_joint_R_2: [6, 0, 0],
      leg_joint_L_1: [-5, 0, 6],
      torso_joint_1: [14, 0, 0],
      arm_joint_L_1: [0, 0, 46],
      arm_joint_R_1: [0, 0, -46],
      arm_joint_L_2: [0, 0, 90],
      arm_joint_R_2: [0, 0, -90],
    },
  },
  {
    key: 'side-kick',
    label: '侧踢',
    joints: {
      leg_joint_R_1: [-15, 0, -92],
      leg_joint_R_2: [0, 0, -6],
      leg_joint_L_1: [0, 0, 12],
      torso_joint_1: [0, 0, -14],
      arm_joint_L_1: [0, 0, 60],
      arm_joint_R_1: [0, 0, -28],
      arm_joint_L_2: [0, 0, 100],
      arm_joint_R_2: [0, 0, -60],
    },
  },
  {
    key: 'high-block',
    label: '上段格挡',
    joints: {
      arm_joint_L_1: [0, 0, 145],
      arm_joint_L_2: [0, 0, 95],
      arm_joint_R_1: [0, 0, -70],
      arm_joint_R_2: [0, 0, -95],
      leg_joint_L_1: [-18, 0, 14],
      leg_joint_R_1: [-6, 0, -16],
      torso_joint_1: [-6, 12, 0],
    },
  },
]

export const FIGURE_LABELS = ['人物一', '人物二', '人物三', '人物四', '人物五']
