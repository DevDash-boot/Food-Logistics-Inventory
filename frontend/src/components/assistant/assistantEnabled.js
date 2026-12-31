// AI 도우미를 보여 줄지 정한다. 배포 서버에는 모델이 없어 배포 빌드에서는 따로 켜야 보인다. env는 import.meta.env
export const assistantEnabled = (env) => Boolean(env.DEV) || env.VITE_ASSISTANT_ENABLED === 'true'
