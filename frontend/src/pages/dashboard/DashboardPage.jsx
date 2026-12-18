// 대시보드: 전체 현황(출고 흐름), 재고 위험 현황, 업무 요약. 시안 5종을 전환해 비교한다.
import DesignSwitcher from '../../components/DesignSwitcher.jsx'
import { useDesign } from '../../components/useDesign.js'
import DockDashboard from './DockDashboard.jsx'
import PlanDashboard from './PlanDashboard.jsx'
import PopDashboard from './PopDashboard.jsx'
import ReceiptDashboard from './ReceiptDashboard.jsx'
import TowerDashboard from './TowerDashboard.jsx'
import ConceptDashboards from './ConceptDashboards.jsx'
import { DASHBOARD_DESIGNS } from './designs.js'
import { useDashboardData } from './useDashboardData.js'

const VIEWS = {
  dock: DockDashboard,
  plan: PlanDashboard,
  tower: TowerDashboard,
  receipt: ReceiptDashboard,
  pop: PopDashboard,
}

function DashboardPage() {
  const data = useDashboardData()
  const [design, setDesign] = useDesign('dashboard', DASHBOARD_DESIGNS)
  const View = VIEWS[design]

  return (
    <>
      {View ? <View data={data} /> : <ConceptDashboards data={data} design={design} />}
      <DesignSwitcher options={DASHBOARD_DESIGNS} value={design} onChange={setDesign} />
    </>
  )
}

export default DashboardPage
