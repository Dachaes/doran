import { requestRoom } from '../room/api/roomApi'
import type { RoomSession } from '../room/types'

export const memoryApi = {
  select: (
    code: string,
    session: RoomSession,
    index: number,
    gameNumber: number,
    revision: number,
  ) =>
    requestRoom(code, session, '/cards', {
      method: 'POST',
      body: JSON.stringify({ index, gameNumber, revision }),
    }),
}
