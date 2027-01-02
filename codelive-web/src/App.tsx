import { Navigate, Route, Routes } from "react-router"
import { LoginPage } from "@/features/auth/LoginPage"
import { ProtectedRoute } from "@/features/auth/ProtectedRoute"
import { PublicOnlyRoute } from "@/features/auth/PublicOnlyRoute"
import { RegisterPage } from "@/features/auth/RegisterPage"
import { JoinPage } from "@/features/join/JoinPage"
import { HostRoomWorkspacePage } from "@/features/rooms/HostRoomWorkspacePage"
import { HostShellPage } from "@/features/rooms/HostShellPage"
import { SpectatorRoomPage } from "@/features/spectator/SpectatorRoomPage"

export default function App() {
  return (
    <Routes>
      <Route path="/join" element={<JoinPage />} />
      <Route path="/join/:code" element={<JoinPage />} />
      <Route path="/watch/:code" element={<SpectatorRoomPage />} />
      <Route element={<PublicOnlyRoute />}>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
      </Route>
      <Route element={<ProtectedRoute />}>
        <Route path="/" element={<HostShellPage />} />
        <Route path="/rooms/:code/workspace" element={<HostRoomWorkspacePage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
