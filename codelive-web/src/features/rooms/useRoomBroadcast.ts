import { useEffect, useRef } from "react"
import { Client } from "@stomp/stompjs"

function wsUrl(): string {
  const protocol = window.location.protocol === "https:" ? "wss:" : "ws:"
  return `${protocol}//${window.location.host}/ws-codelive`
}

export function useRoomBroadcast(code: string | undefined) {
  const clientRef = useRef<Client | null>(null)
  const connectedRef = useRef(false)

  useEffect(() => {
    if (!code) {
      return
    }
    connectedRef.current = false
    const client = new Client({
      brokerURL: wsUrl(),
      reconnectDelay: 5000,
      onConnect: () => {
        connectedRef.current = true
      },
      onWebSocketClose: () => {
        connectedRef.current = false
      },
      onStompError: () => {},
      onWebSocketError: () => {},
    })
    clientRef.current = client
    client.activate()
    return () => {
      connectedRef.current = false
      clientRef.current = null
      void client.deactivate()
    }
  }, [code])

  return (fileId: string, content: string) => {
    const client = clientRef.current
    if (!client || !connectedRef.current) {
      return
    }
    client.publish({
      destination: `/app/room/${code}/editor`,
      body: JSON.stringify({ fileId, content }),
    })
  }
}
