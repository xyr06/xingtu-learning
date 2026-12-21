export const defaultPersonalProfile = {
	mobile: '',
	nickname: '',
	avatar: '',
	birthDate: '',
	gender: '',
	province: '',
	city: '',
	schoolStage: '',
	schoolName: '',
	school: '',
	major: '',
	grade: '',
	availableStudyHours: null,
	availableStudyMinutes: null,
	availableStudyTime: '',
	learningPreference: []
};

export const learningProfiles = [{
		profileId: 'P20260527001',
		courseName: '数据结构',
		foundationLevel: '基础一般',
		learningGoal: '两周内掌握树、图和排序算法，完成期末复习。',
		learningHistory: '已学习线性表和栈队列，对递归和树结构掌握不稳定。',
		weakPoints: ['递归', '树结构', '复杂度分析'],
		cognitiveStyle: '偏实践型，适合通过代码案例和图解理解抽象概念。',
		errorPreference: ['边界条件遗漏', '概念混淆'],
		resourcePreference: ['代码案例', '图解资料', '练习题'],
		availableTime: '每天 1-2 小时',
		plannedDuration: '14 天',
		learningPath: {
			status: 'generated',
			overview: '先补递归与树，再进入图和排序，最后用综合题完成复盘。',
			startDate: '2026-05-27',
			endDate: '2026-06-09',
			milestones: [{
					id: 'start',
					type: 'start',
					title: '起点',
					target: '明确考试范围与薄弱点',
					planDate: '05/27',
					color: '#111111'
				},
				{
					id: 'tree',
					type: 'milestone',
					title: '树结构',
					target: '掌握二叉树遍历与递归写法',
					planDate: '05/30',
					color: '#2f80ed'
				},
				{
					id: 'graph',
					type: 'milestone',
					title: '图算法',
					target: '完成 DFS、BFS 与最短路基础题',
					planDate: '06/03',
					color: '#00a676'
				},
				{
					id: 'sort',
					type: 'milestone',
					title: '排序算法',
					target: '比较常见排序复杂度与适用场景',
					planDate: '06/06',
					color: '#ff8a00'
				},
				{
					id: 'finish',
					type: 'finish',
					title: '终点',
					target: '完成期末综合复盘',
					planDate: '06/09',
					color: '#7c3aed'
				}
			],
			todayPlan: {
				date: '2026-05-28',
				title: '递归与二叉树遍历',
				knowledgePoint: '前序、中序、后序遍历',
				estimatedMinutes: 90,
				status: 'doing',
				completionRate: 40,
				quality: ''
			}
		},
		status: 'active',
		createTime: '2026-05-27'
	},
	{
		profileId: 'P20260512002',
		courseName: 'Java 项目实训',
		foundationLevel: '入门完成',
		learningGoal: '完成 Spring Boot 小组项目接口开发。',
		learningHistory: '已掌握基础语法，正在补充 Web 开发和数据库操作。',
		weakPoints: ['接口分层', 'SQL 设计'],
		cognitiveStyle: '任务驱动型，适合边做项目边补知识。',
		errorPreference: ['依赖配置错误', '异常处理遗漏'],
		resourcePreference: ['项目案例', '代码模板'],
		availableTime: '每周 8 小时',
		plannedDuration: '21 天',
		status: 'archived',
		createTime: '2026-05-12'
	},
	{
		profileId: 'P20260428003',
		courseName: '软件设计大赛备赛',
		foundationLevel: '有项目基础',
		learningGoal: '完成多智能体个性化学习系统的演示版本。',
		learningHistory: '已完成前后端基础框架，正在补齐画像和资源生成闭环。',
		weakPoints: ['系统集成', '演示流程', '文档整理'],
		cognitiveStyle: '目标导向型，适合用清单拆解任务并快速验证。',
		errorPreference: ['接口字段不一致', '功能边界发散'],
		resourcePreference: ['流程图', '代码示例', '演示脚本'],
		availableTime: '每天 2 小时',
		plannedDuration: '30 天',
		status: 'archived',
		createTime: '2026-04-28'
	}
];

export const getCurrentLearningProfile = () => {
	return learningProfiles.find(item => item.status === 'active') || null;
};

export const getLearningProfileById = (profileId) => {
	return learningProfiles.find(item => item.profileId === profileId) || getCurrentLearningProfile();
};

export const getSavedPersonalProfile = () => {
	return uni.getStorageSync('personalProfile') || {};
};

export const buildPersonalProfile = (apiData = {}) => {
	const savedProfile = getSavedPersonalProfile();
	const mergedProfile = {
		...defaultPersonalProfile,
		...savedProfile,
		...apiData
	};
	const schoolStage = mergedProfile.schoolStage;
	const schoolName = mergedProfile.schoolName;
	const hours = mergedProfile.availableStudyHours;
	const minutes = mergedProfile.availableStudyMinutes;

	return {
		...mergedProfile,
		school: schoolStage && schoolName ? `${schoolStage}-${schoolName}` : mergedProfile.school,
		availableStudyTime: mergedProfile.availableStudyTime || buildAvailableStudyTime(hours, minutes),
		learningPreference: Array.isArray(apiData.learningPreference)
			? apiData.learningPreference
			: (Array.isArray(savedProfile.learningPreference)
				? savedProfile.learningPreference
				: defaultPersonalProfile.learningPreference)
	};
};

const buildAvailableStudyTime = (hours, minutes) => {
	const h = Number(hours || 0);
	const m = Number(minutes || 0);
	if (h <= 0 && m <= 0) return '';
	if (h <= 0) return `${m}分钟`;
	if (m <= 0) return `${h}小时`;
	return `${h}小时${m}分钟`;
};
