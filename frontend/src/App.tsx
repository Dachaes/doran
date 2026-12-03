import { RoomRouter } from './features/room/RoomRouter'
import { ScrollLockButton } from './features/scroll-lock/ScrollLockButton'

// 앱의 최상위 화면입니다. 실제 URL별 화면 선택은 방 기능의 라우터에 맡깁니다.
// 스크롤 잠금 버튼은 모든 화면에서 보이도록 라우터 바깥에 둡니다.
export default function App() {
  return (
    <>
      <RoomRouter />
      <ScrollLockButton />
    </>
  )
}
