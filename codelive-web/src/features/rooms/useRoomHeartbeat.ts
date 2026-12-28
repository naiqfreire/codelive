import { useEffect } from "react"
import { Client } from "@stomp/stompjs"

export const HEARTBEAT_INTERVAL_MS = 10_000

function wsUrl(): string {
  const protocol = window.location.protocol === "https:" ? "wss:" : "ws:"
  return `${protocol}//${window.location.host}/ws-codelive`
}

export function useRoomHeartbeat(code: string | undefined, enabled: boolean) {
  useEffect(() => {
    if (!code || !enabled) {
      return
    }

    let intervalId: number | undefined
    const clearPing = () => {
      if (intervalId !== undefined) {
        window.clearInterval(intervalId)
        intervalId = undefined
      }
    }

    const client = new Client({
      brokerURL: wsUrl(),
      reconnectDelay: 5000,
      onConnect: () => {
        clearPing()
        const ping = () => client.publish({ destination: `/app/room/${code}/heartbeat` })
        ping()
        intervalId = window.setInterval(ping, HEARTBEAT_INTERVAL_MS)
      },
      onWebSocketClose: clearPing,
      onStompError: () => {},
      onWebSocketError: () => {},
    })

    client.activate()

    return () => {
      clearPing()
      void client.deactivate()
    }
  }, [code, enabled])
}
