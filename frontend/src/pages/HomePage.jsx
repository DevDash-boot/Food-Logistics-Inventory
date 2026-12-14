import { Link } from 'react-router'

// 물류 흐름 순서대로 각 업무 화면으로 이동한다.
const steps = [
  { to: '/inbound', title: '입고', text: '입고 예정 확인, 검수, 격리' },
  { to: '/inbound/putaway', title: '적재', text: '검수한 LOT를 보관 위치에 적치' },
  { to: '/inventory', title: '재고', text: 'LOT·유통기한별 가용 수량 확인' },
  { to: '/outbound', title: '출고', text: 'FEFO 할당, 피킹, 검수, 확정' },
  { to: '/returns', title: '반품', text: '반품 검수 후 재입고·격리·폐기' },
]

function HomePage() {
  return (
    <>
      <title>Food Logistics WMS</title>
      <h1 className="text-2xl font-bold">대시보드</h1>
      <p className="mt-1 text-base-content/70">입고부터 반품까지의 업무를 순서대로 처리합니다.</p>

      <ol className="mt-6 grid gap-px overflow-hidden rounded-box border border-base-300 bg-base-300 sm:grid-cols-2 xl:grid-cols-5">
        {steps.map((step) => (
          <li key={step.to} className="bg-base-100">
            <Link to={step.to} className="block h-full p-5 hover:bg-base-200">
              <span className="text-lg font-bold text-primary">{step.title}</span>
              <span className="mt-2 block text-sm text-base-content/70">{step.text}</span>
            </Link>
          </li>
        ))}
      </ol>
    </>
  )
}

export default HomePage
