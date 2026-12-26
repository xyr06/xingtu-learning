import { getStageTasksApi } from '@/api/task.js';
import { getTodayLearningPlanApi } from '@/api/path.js';

// V015 uses legacy-<profile_id>. Never send that key to a v2 day or draft endpoint.
export async function mergeLegacyProjects(items) {
    const migrated = new Map();
    const projects = [];
    for (const p of items) {
        if (p.status !== 'LEGACY') {
            projects.push(p);
            continue;
        }
        const profileId = p.profileId || p.projectId.replace(/^legacy-/, '');
        migrated.set(profileId, p);
    }
    const [tasks, current] = await Promise.all([
        getStageTasksApi({ purpose: 'profile_update' }),
        getTodayLearningPlanApi()
    ]);
    const active = new Set((tasks.data || []).filter(t => t.pathId && t.profileId).map(t => t.profileId));
    const primary = current.data;
    if (primary?.profileId && primary.pathId) active.add(primary.profileId);
    for (const id of active) {
        if (!migrated.has(id)) migrated.set(id, { projectId: 'legacy-' + id, status: 'LEGACY' });
    }
    const legacy = await Promise.all([...migrated].map(async ([profileId, p]) => {
        const data = primary?.profileId === profileId ? primary : (await getTodayLearningPlanApi({ profileId })).data;
        if (data?.profileId && data.profileId !== profileId) throw Error('学习画像与计划不匹配，请刷新。');
        const day = data?.todayPlan;
        const progress = data?.completionProgress ?? data?.pathProgress;
        const complete = progress === 100;
        const live = !complete && !!(day?.dailyPlanId || (active.has(profileId) && data?.pathId));
        return {
            ...p, profileId, title: data?.courseName || p.title || '历史学习项目',
            filterGroup: complete ? 'COMPLETED' : live ? 'ACTIVE' : 'LEGACY',
            statusLabel: complete ? '已完成' : live ? '进行中' : '历史项目',
            stageTitle: data?.currentPhase?.title || '',
            goal: day?.title || p.goal || '',
            totalDays: null, overallProgress: Number.isFinite(progress) ? progress : null,
            todayMinutesPlanned: day?.estimatedMinutes ?? null, todayTotalUnits: null,
            dailyPlanId: day?.dailyPlanId, date: day?.date
        };
    }));
    return [...projects, ...legacy];
}
