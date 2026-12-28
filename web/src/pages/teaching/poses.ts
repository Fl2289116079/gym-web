/** 教学演示（FR-20）：预设跆拳道动作库。
 *  数值 = 各关节在 rest 姿势上叠加的「世界系欧拉增量（度）」，由 rig.ts buildPose 经
 *  父骨骼 rest 世界四元数共轭落地。世界系约定按 RiggedFigure 实测（rest 脚尖/膝盖朝 +Z）：模型面朝 +Z、
 *  左 = +X、上 = +Y——X=俯仰（腿 X 负=向前踢；脊柱 X 正=前倾）、Y=转身、
 *  Z=侧向抬落（左臂抬起 − / 右臂抬起 +）。对称动作左右数值相同；
 *  调整姿势直接改这里，浏览器即刻热更 */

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
      arm_joint_L_1: [0, 0, -88],
      arm_joint_R_1: [0, 0, 88],
      arm_joint_L_2: [-8, 0, -4],
      arm_joint_R_2: [-8, 0, 4],
    },
  },
  {
    key: 'horse-punch',
    label: '马步冲拳',
    joints: {
      leg_joint_L_1: [-85, 0, 22],
      leg_joint_R_1: [-85, 0, -22],
      leg_joint_L_2: [85, 0, -12],
      leg_joint_R_2: [85, 0, 12],
      torso_joint_2: [12, 0, 0],
      arm_joint_R_1: [0, 95, 0],
      arm_joint_R_2: [0, 0, 0],
      arm_joint_L_1: [0, 0, -85],
      arm_joint_L_2: [-95, 0, 0],
    },
  },
  {
    key: 'front-kick',
    label: '前踢',
    joints: {
      leg_joint_R_1: [-95, 0, 0],
      leg_joint_R_2: [0, 0, 0],
      leg_joint_R_3: [-28, 0, 0],
      leg_joint_R_5: [-20, 0, 0],
      torso_joint_2: [-4, 0, 0],
      arm_joint_L_1: [0, -40, -38],
      arm_joint_L_2: [-95, 0, 0],
      arm_joint_R_1: [0, 42, 38],
      arm_joint_R_2: [-95, 0, 0],
    },
  },
  {
    key: 'round-kick',
    label: '横踢',
    joints: {
      leg_joint_R_1: [-75, 0, -38],
      leg_joint_R_2: [0, 0, -40],
      leg_joint_L_1: [0, 0, 12],
      torso_joint_2: [0, -30, 0],
      neck_joint_1: [0, 20, 0],
      arm_joint_L_1: [0, -35, -40],
      arm_joint_L_2: [-100, 0, 0],
      arm_joint_R_1: [0, 30, 45],
      arm_joint_R_2: [-90, 0, 0],
    },
  },
  {
    key: 'axe-kick',
    label: '下劈',
    joints: {
      leg_joint_R_1: [-158, 0, 0],
      leg_joint_R_2: [0, 0, 0],
      leg_joint_R_3: [-30, 0, 0],
      leg_joint_L_1: [0, 0, 8],
      torso_joint_2: [-16, 0, 0],
      arm_joint_L_1: [0, -30, -45],
      arm_joint_L_2: [-90, 0, 0],
      arm_joint_R_1: [0, 30, 45],
      arm_joint_R_2: [-90, 0, 0],
    },
  },
  {
    key: 'side-kick',
    label: '侧踢',
    joints: {
      leg_joint_R_1: [0, 0, -92],
      leg_joint_R_2: [0, 0, 0],
      leg_joint_R_3: [-15, 0, 0],
      leg_joint_L_1: [0, 0, 6],
      torso_joint_2: [0, 0, -16],
      arm_joint_L_1: [0, -40, -50],
      arm_joint_L_2: [-95, 0, 0],
      arm_joint_R_1: [0, 35, 55],
      arm_joint_R_2: [-80, 0, 0],
    },
  },
  {
    key: 'high-block',
    label: '上段格挡',
    joints: {
      arm_joint_L_1: [0, -55, 55],
      arm_joint_L_2: [-100, 0, 0],
      arm_joint_R_1: [0, 0, 80],
      arm_joint_R_2: [-90, 0, 0],
      leg_joint_L_1: [-18, 0, 12],
      leg_joint_R_1: [8, 0, -14],
      torso_joint_2: [6, 12, 0],
    },
  },
]

export const FIGURE_LABELS = ['人物一', '人物二', '人物三', '人物四', '人物五']
