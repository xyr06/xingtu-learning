// 《第2讲 普通最小二乘法》六个完整学习单元（依据 样例2.md 第四节与联调样本.json lessonCase / demoCase）
// 所有来源标注明确区分：original（课件原文）、explained（基于资料讲解）、supplement（星图补充）、external（外部参考）

import jointSample from './joint-sample.v1.json';

const lessonCase = jointSample.lessonCase;
const demoCase = jointSample.demoCase;

export const OLS_DAY_META = {
	projectId: lessonCase.projectId,
	projectTitle: '计量经济学',
	stageTitle: '第一阶段 · 经典线性回归模型',
	dayId: lessonCase.dayId,
	date: '2026-12-14',
	dayIndex: 4,
	planRev: lessonCase.planRev,
	title: lessonCase.title,
	objective: '从散点图理解残差，独立计算回归系数，再用餐厅选址案例解读回归结果。',
	minutesPlanned: lessonCase.minutes,
	completedUnits: lessonCase.completed,
	totalUnits: lessonCase.units.length,
	assessment: lessonCase.assessment,
	reviewMinutes: lessonCase.reviewMinutes,
	units: [
		...lessonCase.units.map((u, idx) => ({
			unitId: u.unitId,
			ordinal: idx + 1,
			title: u.unitId === 'u1' ? '最小二乘法的原理' : u.title,
			fullTitle: u.title,
			minutes: u.minutes,
			status: u.status,
			kind: 'unit',
			criterion: u.criterion
		})),
		{
			unitId: 'test-d4',
			ordinal: 7,
			title: '综合测试',
			minutes: lessonCase.assessment.minutes,
			status: lessonCase.assessment.status === 'GRADED' ? 'COMPLETED' : 'NOT_STARTED',
			kind: 'test',
			criterion: '覆盖本讲 6 个核心思考问题与计算题'
		},
		{
			unitId: 'review-d4',
			ordinal: 8,
			title: '订正与总结',
			minutes: lessonCase.reviewMinutes,
			status: 'NOT_STARTED',
			kind: 'review',
			criterion: '核对错题与明日巩固安排'
		}
	],
	sources: [
		{
			materialId: 'm1',
			fileRev: 'v1',
			label: '第 2 讲 · 普通最小二乘法',
			pages: 48,
			defaultPage: 40
		}
	],
	teacherHomework: {
		page: 48,
		materialId: 'm1',
		title: '老师布置的课后作业（课件 P48）',
		items: [
			'结合第一讲和第二讲，自学教材第三章',
			'自学教材中 OLS 估计相关的统计知识',
			'完成教材 P34 习题 3、4',
			'完成教材 P62 习题 6'
		],
		note: '当前尚未关联教材，上传对应教材或习题照片后，星图可为你提取原题并提供批改与讲解。'
	}
};

export const OLS_UNITS = {
	u1: {
		unitId: 'u1',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 1,
		total: 6,
		title: '普通最小二乘法的原理',
		minutes: 15,
		tags: ['基础概念'],
		sourcePages: '课件 P5–7',
		next: { unitId: 'u2', title: '一元回归模型与计算', minutes: 25 },
		blocks: [
			{
				id: 'u1-b1',
				type: 'heading',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p5'],
				schemaVersion: 1,
				body: { text: '1. 我们为什么需要最小二乘法？', level: 3 }
			},
			{
				id: 'u1-b2',
				type: 'paragraph',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p5'],
				schemaVersion: 1,
				body: {
					text: '假设你在迪士尼乐园工作，需要根据游客的身高预测体重。你收集了一批游客的身高和体重数据，并希望找到一条直线来描述两者之间的关系。\n\n由于每个人的身体状况不同，所有数据点几乎不可能恰好落在同一条直线上。那么，**哪一条直线才是最合适的**？这就是普通最小二乘法（OLS）需要解决的问题。',
					sourceLabel: '基于资料讲解 · P5–6',
					sourcePage: 5,
					materialId: 'm1'
				}
			},
			{
				id: 'u1-b3',
				type: 'heading',
				nodeId: 'olsPrinciple',
				origin: 'original',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: { text: '2. 你需要认识的四个核心概念', level: 3 }
			},
			{
				id: 'u1-b4',
				type: 'table',
				nodeId: 'olsPrinciple',
				origin: 'original',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: {
					caption: '残差与残差平方和定义',
					columns: ['概念', '表达式', '通俗理解'],
					rows: [
						['实际值', 'Y_i', '游客的真实体重'],
						['预测值', 'Ŷ_i', '模型预测的体重'],
						['残差', 'e_i = Y_i − Ŷ_i', '实际值与预测值的差距'],
						['残差平方和', 'Σ e_i²', '所有预测误差平方的总和']
					],
					sourceLabel: '课件原文 · P6',
					sourcePage: 6,
					materialId: 'm1'
				}
			},
			{
				id: 'u1-b5',
				type: 'heading',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: { text: '3. 为什么使用残差平方和？', level: 3 }
			},
			{
				id: 'u1-b6',
				type: 'table',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: {
					caption: '模型 A 与模型 B 残差对比',
					columns: ['样本', '模型 A 残差', '模型 B 残差'],
					rows: [
						['样本 1', '+10', '+2'],
						['样本 2', -10, -2],
						['残差之和', 0, 0],
						['残差平方和', 200, 8]
					],
					sourceLabel: '基于资料讲解 · P6',
					sourcePage: 6,
					materialId: 'm1'
				}
			},
			{
				id: 'u1-b7',
				type: 'paragraph',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: {
					text: '仅仅观察残差之和，两种模型似乎一样好；但模型 B 的预测明显更准确。平方处理既避免了正负残差相互抵消，也使较大的预测误差受到更明显的惩罚。因此，OLS 选择使残差平方和最小的回归系数。'
				}
			},
			{
				id: 'u1-b8',
				type: 'formula',
				nodeId: 'olsPrinciple',
				origin: 'original',
				evidenceIds: ['m1-v1-p7'],
				schemaVersion: 1,
				body: {
					latex: '\\min_{\\hat{\\beta}_0,\\hat{\\beta}_1} \\sum_{i=1}^{n} (Y_i - \\hat{\\beta}_0 - \\hat{\\beta}_1 X_i)^2',
					explain: '寻找一组截距与斜率，使全部样本的残差平方和达到最小。',
					symbols: [
						{ sym: 'Y_i', desc: '第 i 个样本的实际观测值' },
						{ sym: '\\hat{\\beta}_0, \\hat{\\beta}_1', desc: '待估计的样本截距与斜率' },
						{ sym: 'e_i = Y_i - \\hat{Y}_i', desc: '第 i 个样本的拟合残差' }
					],
					sourceLabel: '课件原文 · P7',
					sourcePage: 7,
					materialId: 'm1'
				}
			},
			{
				id: 'u1-b9',
				type: 'demo',
				nodeId: 'olsPrinciple',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p6'],
				schemaVersion: 1,
				body: {
					component: demoCase.component,
					title: '交互演示：拖动拟合直线，观察残差与 SSE 变化',
					caption: '尝试调整截距 a 和斜率 b，对比 (a=0, b=2) 与最优 OLS 解 (a=0.67, b=1.5) 的残差平方和。',
					x: demoCase.x,
					y: demoCase.y,
					initialA: 0,
					initialB: 2,
					optimalA: demoCase.vectors[1].a,
					optimalB: demoCase.vectors[1].b,
					vectors: demoCase.vectors
				}
			},
			{
				id: 'u1-b10',
				type: 'practice',
				nodeId: 'olsPrinciple',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p7'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u1-1',
					unitId: 'u1',
					nodeId: 'olsPrinciple',
					questionType: 'numeric',
					prompt: '某回归模型得到的三个残差分别为 2、−3、1。请计算该模型的残差平方和（SSE）。',
					unit: '',
					expectedAnswer: 14,
					tolerance: 0.001,
					hints: [
						'提示 1：残差平方和是将每个残差分别平方后再相加，注意负数的平方为正数。',
						'提示 2：分别计算 2²、(-3)² 和 1²，再把三项求和。'
					],
					explanation: 'SSE = 2² + (−3)² + 1² = 4 + 9 + 1 = 14。注意负残差平方后不会与正残差抵消。'
				}
			},
			{
				id: 'u1-b11',
				type: 'mastery',
				nodeId: 'olsPrinciple',
				origin: 'explained',
				evidenceIds: ['m1-v1-p47'],
				schemaVersion: 1,
				body: {
					items: [
						'能够解释残差的含义',
						'能够解释为什么不能直接使用残差之和衡量拟合误差',
						'能够独立计算残差平方和'
					]
				}
			}
		]
	},

	u2: {
		unitId: 'u2',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 2,
		total: 6,
		title: '一元回归模型与计算',
		minutes: 25,
		tags: ['重点计算'],
		sourcePages: '课件 P8–16',
		next: { unitId: 'u3', title: '多元回归模型', minutes: 25 },
		blocks: [
			{
				id: 'u2-b1',
				type: 'heading',
				nodeId: 'simpleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p8'],
				schemaVersion: 1,
				body: { text: '1. 必须掌握的最小二乘估计公式', level: 3 }
			},
			{
				id: 'u2-b2',
				type: 'formula',
				nodeId: 'simpleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p9'],
				schemaVersion: 1,
				body: {
					latex: '\\hat{\\beta}_1 = \\frac{\\sum (X_i - \\bar{X})(Y_i - \\bar{Y})}{\\sum (X_i - \\bar{X})^2}, \\quad \\hat{\\beta}_0 = \\bar{Y} - \\hat{\\beta}_1 \\bar{X}',
					explain: '对残差平方和分别对 β̂₀ 与 β̂₁ 求一阶偏导并令其为零，即可解出上述闭式解。',
					derivation: '令 Q(β̂₀, β̂₁) = Σ(Y_i − β̂₀ − β̂₁X_i)²。\n第一步：∂Q/∂β̂₀ = −2Σ(Y_i − β̂₀ − β̂₁X_i) = 0 ⇒ β̂₀ = Ȳ − β̂₁X̄。\n第二步：代入 ∂Q/∂β̂₁ = 0，化简得到斜率分子为离差乘积和，分母为 X 的离差平方和。',
					sourceLabel: '课件原文 · P9–10',
					sourcePage: 9,
					materialId: 'm1'
				}
			},
			{
				id: 'u2-b3',
				type: 'heading',
				nodeId: 'simpleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p14'],
				schemaVersion: 1,
				body: { text: '2. 课件真实案例：身高与体重回归', level: 3 }
			},
			{
				id: 'u2-b4',
				type: 'table',
				nodeId: 'simpleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p14'],
				schemaVersion: 1,
				body: {
					caption: '身高与体重回归结果（课件 P14）',
					columns: ['变量', '回归系数'],
					rows: [
						['常数项 C', 103.3971],
						['身高变量 X', 6.377093]
					],
					sourceLabel: '课件原文 · P14',
					sourcePage: 14,
					materialId: 'm1'
				}
			},
			{
				id: 'u2-b5',
				type: 'case',
				nodeId: 'simpleOls',
				origin: 'explained',
				evidenceIds: ['m1-v1-p14'],
				schemaVersion: 1,
				body: {
					kind: '课件原例',
					title: '根据回归方程预测游客体重',
					condition: '已知回归方程 Ŷ = 103.3971 + 6.377093 X，其中 X 表示身高超过 5 英尺的部分（英寸）。假设某游客的 X = 5。',
					question: '如何计算该游客的预测体重？斜率 6.377093 的经济/实际含义是什么？',
					steps: [
						'将 X = 5 代入样本回归方程：Ŷ = 103.3971 + 6.377093 × 5 = 135.282565。',
						'斜率含义：在样本范围内，身高每多超过 5 英尺 1 个单位，模型预测的平均体重增加约 6.377 个体重单位。',
						'局限提示：仅用身高预测体重忽略了性别、年龄与体脂差异，且不宜过度外推到极端身高。'
					]
				}
			},
			{
				id: 'u2-b6',
				type: 'practice',
				nodeId: 'simpleOls',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p14'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u2-1',
					unitId: 'u2',
					nodeId: 'simpleOls',
					questionType: 'numeric',
					prompt: '沿用课件回归方程 Ŷ = 103.3971 + 6.3771 X，当 X = 10 时，预测体重 Ŷ 约为多少？（保留两位小数）',
					unit: '磅',
					expectedAnswer: 167.17,
					tolerance: 0.05,
					hints: [
						'提示 1：直接将 X = 10 代入 103.3971 + 6.3771 × X。',
						'提示 2：6.3771 × 10 = 63.771，再与截距 103.3971 相加。'
					],
					explanation: 'Ŷ = 103.3971 + 63.771 = 167.1681 ≈ 167.17。'
				}
			},
			{
				id: 'u2-b7',
				type: 'mastery',
				nodeId: 'simpleOls',
				origin: 'explained',
				evidenceIds: ['m1-v1-p16'],
				schemaVersion: 1,
				body: {
					items: [
						'能根据小样本数据手算截距与斜率',
						'能代入回归方程完成点预测并解释斜率含义',
						'能说明一元回归的遗漏变量局限'
					]
				}
			}
		]
	},

	u3: {
		unitId: 'u3',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 3,
		total: 6,
		title: '多元回归模型',
		minutes: 25,
		tags: ['核心知识'],
		sourcePages: '课件 P17–22',
		next: { unitId: 'u4', title: 'OLS 基本假设与估计量性质', minutes: 35 },
		blocks: [
			{
				id: 'u3-b1',
				type: 'heading',
				nodeId: 'multipleOls',
				origin: 'explained',
				evidenceIds: ['m1-v1-p17'],
				schemaVersion: 1,
				body: { text: '1. 为什么一元回归不够用？', level: 3 }
			},
			{
				id: 'u3-b2',
				type: 'paragraph',
				nodeId: 'multipleOls',
				origin: 'explained',
				evidenceIds: ['m1-v1-p17'],
				schemaVersion: 1,
				body: {
					text: '现实经济问题里，结果变量往往同时受多个因素驱动。多元线性回归把其他重要解释变量一并纳入模型，使我们能够在**保持其他解释变量不变**（ceteris paribus）的前提下，单独考察某一变量的偏效应。',
					sourceLabel: '基于资料讲解 · P17–19',
					sourcePage: 17,
					materialId: 'm1'
				}
			},
			{
				id: 'u3-b3',
				type: 'table',
				nodeId: 'multipleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p18'],
				schemaVersion: 1,
				body: {
					caption: '本单元需要掌握的六项核心内容',
					columns: ['知识点', '学习要求'],
					rows: [
						['多元回归的意义', '理解为什么需要多个解释变量'],
						['多元回归方程', '能够根据实际问题建立模型'],
						['控制变量', '理解控制其他因素的含义'],
						['偏回归系数', '能够解释某个变量的独立统计关联'],
						['矩阵表达', '理解 Y、X、β、ε 的含义与维度'],
						['OLS 矩阵解', '理解估计公式及适用条件']
					],
					sourceLabel: '课件原文 · P18–22',
					sourcePage: 18,
					materialId: 'm1'
				}
			},
			{
				id: 'u3-b4',
				type: 'heading',
				nodeId: 'multipleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p20'],
				schemaVersion: 1,
				body: { text: '2. 矩阵表达与 OLS 正规方程解', level: 3 }
			},
			{
				id: 'u3-b5',
				type: 'formula',
				nodeId: 'multipleOls',
				origin: 'original',
				evidenceIds: ['m1-v1-p21'],
				schemaVersion: 1,
				body: {
					latex: '\\begin{gathered} Y = X\\beta + \\varepsilon \\\\[6pt] \\hat{\\beta} = (X^{\\mathsf{T}}X)^{-1}X^{\\mathsf{T}}Y \\end{gathered}',
					explain: '使用这一公式的前提是 XᵀX 可逆，即设计矩阵 X 满足列满秩（不存在完全多重共线性）。',
					symbols: [
						{ sym: 'Y \\;(n \\times 1)', desc: '因变量观测向量' },
						{ sym: 'X \\;(n \\times (k+1))', desc: '包含常数列与 k 个解释变量的设计矩阵' },
						{ sym: '\\beta \\;((k+1) \\times 1)', desc: '待估计的总体回归系数向量' },
						{ sym: '\\varepsilon \\;(n \\times 1)', desc: '不可观测的随机误差项向量' }
					],
					derivation: '目标函数 S(β̂) = (Y − Xβ̂)ᵀ(Y − Xβ̂)。对 β̂ 求矩阵导数并令其为 0，得到正规方程组 XᵀXβ̂ = XᵀY。当 X 列满秩时 XᵀX 正定可逆，左乘 (XᵀX)⁻¹ 即得唯一闭式解。',
					sourceLabel: '课件原文 · P20–22',
					sourcePage: 21,
					materialId: 'm1'
				}
			},
			{
				id: 'u3-b6',
				type: 'callout',
				nodeId: 'partialCoefficient',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p19'],
				schemaVersion: 1,
				body: {
					title: '星图补充 · 矩阵基础快速自查',
					collapsible: true,
					text: '如果对矩阵乘法、转置与逆矩阵感到生疏，可记住两条核心直觉：\n1. 转置 Xᵀ 把行列互换，因此 XᵀX 永远是一个 (k+1)×(k+1) 的对称方阵。\n2. “列满秩”意味着没有任何一个解释变量可以由其余解释变量精确线性拼出（例如同时放“男生哑变量、女生哑变量和常数项”就会导致矩阵不可逆）。'
				}
			},
			{
				id: 'u3-b7',
				type: 'practice',
				nodeId: 'partialCoefficient',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p19'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u3-1',
					unitId: 'u3',
					nodeId: 'partialCoefficient',
					questionType: 'single',
					prompt: '在多元线性回归模型 Y = β₀ + β₁X₁ + β₂X₂ + ε 中，对偏回归系数 β₁ 最准确的解释是？',
					options: [
						{ key: 'A', text: 'X₁ 每增加 1 个单位时，Y 必然增加 β₁ 个单位' },
						{ key: 'B', text: '在保持 X₂ 不变的条件下，X₁ 每增加 1 个单位，Y 的条件期望平均变化 β₁ 个单位' },
						{ key: 'C', text: 'X₁ 与 Y 之间的简单相关系数等于 β₁' },
						{ key: 'D', text: 'β₁ 反映了 X₁ 和 X₂ 对 Y 的联合影响总和' }
					],
					expectedAnswer: 'B',
					hints: [
						'提示 1：偏回归系数强调的是“控制其他解释变量不变”下的平均边际变化。',
						'提示 2：注意区分平均变化（条件期望）与逐个样本的必然变化。'
					],
					explanation: '正确答案为 B。偏回归系数衡量的是“控制模型中其他变量不变”时，该解释变量每变动 1 个单位引起的因变量均值变化，而非因果必然或简单相关系数。'
				}
			},
			{
				id: 'u3-b8',
				type: 'mastery',
				nodeId: 'partialCoefficient',
				origin: 'explained',
				evidenceIds: ['m1-v1-p47'],
				schemaVersion: 1,
				body: {
					items: [
						'解释偏回归系数时明确写出“在保持其他变量不变的条件下”',
						'能说出 Y、X、β、ε 的矩阵维度',
						'能说明为何需要 XᵀX 可逆（无完全多重共线性）'
					]
				}
			}
		]
	},

	u4: {
		unitId: 'u4',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 4,
		total: 6,
		title: 'OLS 基本假设与估计量性质',
		minutes: 35,
		tags: ['重点难点'],
		sourcePages: '课件 P23–35',
		next: { unitId: 'u5', title: '肯德基餐厅选址案例', minutes: 20 },
		blocks: [
			{
				id: 'u4-b1',
				type: 'heading',
				nodeId: 'olsAssumptions',
				origin: 'original',
				evidenceIds: ['m1-v1-p28'],
				schemaVersion: 1,
				body: { text: '1. 经典线性回归模型的六条基本假设', level: 3 }
			},
			{
				id: 'u4-b2',
				type: 'table',
				nodeId: 'olsAssumptions',
				origin: 'original',
				evidenceIds: ['m1-v1-p28'],
				schemaVersion: 1,
				body: {
					caption: 'CLRM 基本假设速览（课件 P28–30）',
					columns: ['基本假设', '核心要求', '违反时的主要影响'],
					rows: [
						['模型正确设定', '对参数线性，变量与函数形式合理', '估计量产生设定偏误'],
						['误差项均值为零', 'E(ε_i) = 0', '截距项估计有偏'],
						['解释变量外生性', 'E(ε_i | X) = 0', '斜率估计有偏且不一致'],
						['无序列相关', 'Cov(ε_i, ε_j | X) = 0 (i ≠ j)', '仍无偏，但不再有效，标准误失真'],
						['同方差', 'Var(ε_i | X) = σ²', '仍无偏，但不再是最小方差（非 BLUE）'],
						['无完全多重共线性', 'rank(X) = k + 1', 'XᵀX 不可逆，无法唯一求解']
					],
					sourceLabel: '课件原文 · P28–30',
					sourcePage: 28,
					materialId: 'm1'
				}
			},
			{
				id: 'u4-b3',
				type: 'heading',
				nodeId: 'blueProperty',
				origin: 'original',
				evidenceIds: ['m1-v1-p31'],
				schemaVersion: 1,
				body: { text: '2. 无偏性、有效性、一致性与 BLUE', level: 3 }
			},
			{
				id: 'u4-b4',
				type: 'table',
				nodeId: 'blueProperty',
				origin: 'explained',
				evidenceIds: ['m1-v1-p32'],
				schemaVersion: 1,
				body: {
					caption: 'OLS 估计量的三大统计性质',
					columns: ['性质', '通俗理解'],
					rows: [
						['无偏性', '重复抽样时，估计量的期望等于真实参数 E(β̂) = β'],
						['有效性', '在同类无偏估计量中具有最小方差'],
						['一致性', '样本量 n → ∞ 时，估计量依概率收敛于真实参数']
					]
				}
			},
			{
				id: 'u4-b5',
				type: 'callout',
				nodeId: 'blueProperty',
				origin: 'explained',
				evidenceIds: ['m1-v1-p35'],
				schemaVersion: 1,
				body: {
					title: '易错辨析 · BLUE 的边界',
					text: 'BLUE（Best Linear Unbiased Estimator，最佳线性无偏估计量）是指在高斯—马尔可夫条件下，OLS 在**所有线性无偏估计量**中方差最小。它并不代表任何情况下 OLS 都是最好的估计方法，也不意味着单次抽样结果必然等于真实参数。'
				}
			},
			{
				id: 'u4-b6',
				type: 'practice',
				nodeId: 'olsAssumptions',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p35'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u4-1',
					unitId: 'u4',
					nodeId: 'olsAssumptions',
					questionType: 'judge',
					prompt: '判断：当线性回归模型存在异方差（但其余经典假设均满足）时，OLS 估计量一定会变成有偏估计量。',
					options: [
						{ key: 'T', text: '正确' },
						{ key: 'F', text: '错误' }
					],
					expectedAnswer: 'F',
					hints: [
						'提示 1：回顾证明无偏性 E(β̂) = β 时用到了哪些假设？',
						'提示 2：证明无偏性并不需要同方差假设，同方差决定的是方差公式与 BLUE 有效性。'
					],
					explanation: '正确答案为「错误」。异方差不会破坏无偏性和一致性，但会使 OLS 失去有效性（不再是 BLUE），且常规标准误和 t 检验失效。'
				}
			},
			{
				id: 'u4-b7',
				type: 'mastery',
				nodeId: 'blueProperty',
				origin: 'explained',
				evidenceIds: ['m1-v1-p47'],
				schemaVersion: 1,
				body: {
					items: [
						'能准确区分无偏性（小样本性质）与一致性（大样本性质）',
						'能判断异方差或序列相关对无偏性与有效性的不同影响',
						'能准确解释 BLUE 中 Best 的限定范围'
					]
				}
			}
		]
	},

	u5: {
		unitId: 'u5',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 5,
		total: 6,
		title: '肯德基餐厅选址案例',
		minutes: 20,
		tags: ['综合应用'],
		sourcePages: '课件 P36–41',
		next: { unitId: 'u6', title: '回归模型的拟合优度', minutes: 20 },
		blocks: [
			{
				id: 'u5-b1',
				type: 'heading',
				nodeId: 'partialCoefficient',
				origin: 'original',
				evidenceIds: ['m1-v1-p36'],
				schemaVersion: 1,
				body: { text: '1. 研究问题与回归模型设定', level: 3 }
			},
			{
				id: 'u5-b2',
				type: 'paragraph',
				nodeId: 'partialCoefficient',
				origin: 'explained',
				evidenceIds: ['m1-v1-p36'],
				schemaVersion: 1,
				body: {
					text: '餐厅选址团队想弄清：**周边居民收入水平与肯德基餐厅销售量之间有什么关系？** 为避免商圈人流和竞争格局干扰判断，模型同时引入了竞争对手数量与周边居住人口作为控制变量。',
					sourceLabel: '基于资料讲解 · P36–39',
					sourcePage: 36,
					materialId: 'm1'
				}
			},
			{
				id: 'u5-b3',
				type: 'formula',
				nodeId: 'partialCoefficient',
				origin: 'original',
				evidenceIds: ['m1-v1-p37'],
				schemaVersion: 1,
				body: {
					latex: 'Y_i = \\beta_0 + \\beta_1 N_i + \\beta_2 P_i + \\beta_3 I_i + \\varepsilon_i',
					explain: 'Y 为餐厅销售量，N 为周边直接竞争对手数量，P 为周边居住人口数量，I 为周边居民平均收入水平。',
					sourceLabel: '课件原文 · P37',
					sourcePage: 37,
					materialId: 'm1'
				}
			},
			{
				id: 'u5-b4',
				type: 'heading',
				nodeId: 'partialCoefficient',
				origin: 'original',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: { text: '2. 老师课件中的回归结果（P40）', level: 3 }
			},
			{
				...lessonCase.sampleBlock,
				body: {
					...lessonCase.sampleBlock.body,
					caption: '肯德基选址多元回归估计系数（点击任意单元格可向星图追问）',
					sourceLabel: '课件原文 · P40 回归报告',
					sourcePage: 40,
					materialId: 'm1'
				}
			},
			{
				id: 'u5-b6',
				type: 'callout',
				nodeId: 'partialCoefficient',
				origin: 'explained',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: {
					title: '引导思考 · 为什么 N 的系数是负的？',
					text: '我们研究的是居民收入 I 与销售额 Y 的关系，为什么还要把竞争对手数量 N 和人口 P 放进模型？而 N 的系数为 −9074.674 又意味着什么？\n\n点击上方表格中的 N 行，或点击下方「引用此段」向星图追问。'
				}
			},
			{
				id: 'u5-b7',
				type: 'case',
				nodeId: 'partialCoefficient',
				origin: 'explained',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: {
					kind: '课件原例',
					title: '逐项解读回归系数与因果边界',
					condition: '依据课件 P40 回归结果：C = 102192.4，N = −9074.674，P = 0.354668，I = 1.287923，R² = 0.618154，调整后 R² = 0.578653。',
					question: '1) 哪些变量属于控制变量？2) 如何解释 N 和 I 的系数？3) 能否断言收入上升一定导致销售额增加？',
					steps: [
						'控制变量：周边直接竞争对手数量 N 和周边居住人口数量 P。纳入它们可以减少遗漏变量偏误。',
						'解释 N = −9074.674：在保持周边人口 P 和居民平均收入 I 不变的条件下，周边直接竞争对手每增加 1 家，餐厅预测销售量平均减少约 9074.674 个销售单位。',
						'解释 I = 1.287923：在保持竞争对手数量 N 和周边人口 P 不变的条件下，周边居民平均收入每提高 1 个单位，餐厅预测销售量平均增加约 1.288 个销售单位。',
						'因果边界：横截面 OLS 系数反映的是控制 N、P 后的条件统计关联，不能仅凭此断言收入上升必然因果地导致销售额增加（仍可能存在商圈交通、租金等未观测混杂因素）。'
					]
				}
			},
			{
				id: 'u5-b8',
				type: 'practice',
				nodeId: 'partialCoefficient',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u5-1',
					unitId: 'u5',
					nodeId: 'partialCoefficient',
					questionType: 'short_text',
					prompt: '请用一句话完整解释回归表中变量 N 的系数 −9074.674（需体现控制变量前提）。',
					expectedKeywords: ['保持', '不变', '竞争对手', '减少', '9074'],
					sampleAnswer: '在保持周边居住人口数量和居民平均收入不变的条件下，周边直接竞争对手每增加 1 家，肯德基餐厅的平均销售量预计减少约 9074.674 个单位。',
					hints: [
						'提示 1：开头要先声明哪些其他变量保持不变。',
						'提示 2：明确指出负号代表销售量“平均减少”，不要漏掉“平均/预计”。'
					],
					explanation: '偏回归系数解读三要素：① 控制其他变量（P 与 I）不变；② X 变动 1 个单位；③ Y 的平均值减少约 9074.674。'
				}
			},
			{
				id: 'u5-b9',
				type: 'mastery',
				nodeId: 'partialCoefficient',
				origin: 'explained',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: {
					items: [
						'能正确识别研究核心变量与控制变量',
						'能规范解读负号偏回归系数 −9074.674',
						'能说明统计关联与因果推断之间的界限'
					]
				}
			}
		]
	},

	u6: {
		unitId: 'u6',
		dayId: 'd4',
		projectId: 'metrics',
		projectTitle: '计量经济学',
		revision: 1,
		ordinal: 6,
		total: 6,
		title: '回归模型的拟合优度',
		minutes: 20,
		tags: ['重点辨析'],
		sourcePages: '课件 P42–46',
		next: null,
		blocks: [
			{
				id: 'u6-b1',
				type: 'heading',
				nodeId: 'goodnessOfFit',
				origin: 'original',
				evidenceIds: ['m1-v1-p42'],
				schemaVersion: 1,
				body: { text: '1. 判定系数 R² 与调整后的 R²', level: 3 }
			},
			{
				id: 'u6-b2',
				type: 'formula',
				nodeId: 'goodnessOfFit',
				origin: 'original',
				evidenceIds: ['m1-v1-p44'],
				schemaVersion: 1,
				body: {
					latex: 'R^2 = 1 - \\frac{\\mathrm{RSS}}{\\mathrm{TSS}}, \\qquad \\bar{R}^2 = 1 - (1 - R^2)\\frac{n - 1}{n - k - 1}',
					explain: '在含截距的常规 OLS 模型中，TSS = ESS + RSS；k 为不含截距的解释变量个数。增加任意解释变量都会使 R² 不降，因此引入自由度惩罚得到调整后判定系数。',
					sourceLabel: '课件原文 · P43–45',
					sourcePage: 44,
					materialId: 'm1'
				}
			},
			{
				id: 'u6-b3',
				type: 'paragraph',
				nodeId: 'goodnessOfFit',
				origin: 'explained',
				evidenceIds: ['m1-v1-p40-coefs'],
				schemaVersion: 1,
				body: {
					text: '回到上一单元的肯德基选址案例（课件 P40）：R² = 0.618154，调整后 R² = 0.578653。这说明模型解释了样本中约 **61.82%** 的销售量变异，但并不能直接证明变量选择正确或存在因果关系。',
					sourceLabel: '基于资料讲解 · P40, P46',
					sourcePage: 46,
					materialId: 'm1'
				}
			},
			{
				id: 'u6-b4',
				type: 'callout',
				nodeId: 'goodnessOfFit',
				origin: 'original',
				evidenceIds: ['m1-v1-p47'],
				schemaVersion: 1,
				body: {
					title: '本讲第 6 个核心思考问题（P47）',
					text: '判断回归方程估计的好坏，是否主要看调整后的判定系数？\n\n结论：**不是**。评价模型还需结合理论依据、外生性与基本假设是否成立、系数符号与经济显著性、以及是否存在过拟合或遗漏关键变量。'
				}
			},
			{
				id: 'u6-b5',
				type: 'practice',
				nodeId: 'goodnessOfFit',
				origin: 'supplement',
				evidenceIds: ['m1-v1-p46'],
				schemaVersion: 1,
				body: {
					practiceId: 'prac-u6-1',
					unitId: 'u6',
					nodeId: 'goodnessOfFit',
					questionType: 'single',
					prompt: '向一个含截距的多元线性回归模型中新增一个与因变量毫无关系的随机变量，以下哪项必然成立？',
					options: [
						{ key: 'A', text: 'R² 保持不变或上升，调整后的 R² 可能下降' },
						{ key: 'B', text: 'R² 与调整后的 R² 都会上升' },
						{ key: 'C', text: 'R² 必然下降' },
						{ key: 'D', text: '残差平方和 RSS 必然增大' }
					],
					expectedAnswer: 'A',
					hints: [
						'提示 1：新增变量只会扩大回归投影空间，RSS 不会增大。',
						'提示 2：调整后的 R² 分母 n − k − 1 减小，若新增变量解释力极弱，调整后的 R² 会下降。'
					],
					explanation: '正确答案为 A。普通 R² 对新增变量单调不减，而调整后的 R² 对自由度损失进行了惩罚，加入无关变量时往往下降。'
				}
			},
			{
				id: 'u6-b6',
				type: 'mastery',
				nodeId: 'goodnessOfFit',
				origin: 'explained',
				evidenceIds: ['m1-v1-p47'],
				schemaVersion: 1,
				body: {
					items: [
						'能区分 TSS、ESS、RSS 及 R² 的计算关系',
						'能解释为何引入调整后的判定系数',
						'能说明为何不能只靠 R² 评判回归模型优劣'
					]
				}
			}
		]
	}
};

export function getMockUnit(unitId) {
	return OLS_UNITS[unitId] || OLS_UNITS.u3;
}

export function getMockPracticeVariant(unitId, previousId, intent) {
	const bank = {
		u1: [
			{
				practiceId: 'prac-u1-2',
				unitId: 'u1',
				nodeId: 'olsPrinciple',
				questionType: 'numeric',
				prompt: '【换题 · 变式】某回归模型四个样本的残差分别为 −1、3、0、−2，请计算残差平方和（SSE）。',
				unit: '',
				expectedAnswer: 14,
				tolerance: 0.001,
				hints: ['分别对 −1、3、0、−2 平方后求和。'],
				explanation: 'SSE = (−1)² + 3² + 0² + (−2)² = 1 + 9 + 0 + 4 = 14。'
			},
			{
				practiceId: 'prac-u1-3',
				unitId: 'u1',
				nodeId: 'olsPrinciple',
				questionType: 'numeric',
				prompt: '【换题 · 变式】样本实际值 Y = [4, 7, 9]，模型预测值 Ŷ = [5, 6, 7]，请计算残差平方和（SSE）。',
				unit: '',
				expectedAnswer: 6,
				tolerance: 0.001,
				hints: ['先逐个求残差 e_i = Y_i − Ŷ_i，分别为 −1、1、2。'],
				explanation: 'e = [−1, 1, 2]，SSE = (−1)² + 1² + 2² = 1 + 1 + 4 = 6。'
			}
		],
		u5: [
			{
				practiceId: 'prac-u5-2',
				unitId: 'u5',
				nodeId: 'partialCoefficient',
				questionType: 'single',
				prompt: `【针对薄弱点 · ${intent === 'target_error' ? '偏回归系数专项' : '变式'}】在肯德基选址回归中，I 的系数为 1.287923。以下说法正确的是？`,
				options: [
					{ key: 'A', text: '只要提高当地居民收入，肯德基销售额就一定增长 1.288' },
					{ key: 'B', text: '在控制竞争对手数量 N 和周边人口 P 不变时，居民平均收入每增加 1 单位，预计销售额平均增加约 1.288 单位' },
					{ key: 'C', text: '收入对销售额的贡献大于竞争对手数量，因为 1.288 > −9074.674' },
					{ key: 'D', text: '常数项 102192.4 说明没有人口和收入时餐厅也能卖这么多' }
				],
				expectedAnswer: 'B',
				hints: ['不同变量量纲不同，不能直接比较系数绝对值大小，也不可把回归关联直接当成必然因果。'],
				explanation: '正确答案为 B。C 错在忽略变量单位差异；A 错在混淆关联与必然因果；D 错在样本外推到 N=P=I=0 没有现实意义。'
			}
		]
	};
	const list = bank[unitId] || bank.u5;
	return list.find(q => q.practiceId !== previousId) || list[0];
}
