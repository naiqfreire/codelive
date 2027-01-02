import { useState } from "react"
import Editor from "@monaco-editor/react"
import { Minus, Plus } from "@phosphor-icons/react"
import { Button } from "@/components/ui/button"

type SpectatorViewerProps = {
  fileName: string | null
  content: string
  language?: string
}

const FONT_MIN = 10
const FONT_MAX = 28

export function SpectatorViewer({ fileName, content, language = "plaintext" }: SpectatorViewerProps) {
  const [theme, setTheme] = useState("vs-dark")
  const [fontSize, setFontSize] = useState(14)

  return (
    <div className="flex h-full flex-col gap-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-mono text-sm break-words">{fileName ?? "No file selected"}</span>
        <div className="flex flex-wrap items-center gap-2">
          <label className="flex items-center gap-2 text-sm text-muted-foreground">
            <span>Theme</span>
            <select
              aria-label="Viewer theme"
              value={theme}
              onChange={(event) => setTheme(event.target.value)}
              className="h-9 rounded-md border border-border bg-background px-2 text-sm text-foreground"
            >
              <option value="vs-dark">Dark</option>
              <option value="light">Light</option>
            </select>
          </label>
          <div className="flex items-center gap-1">
            <Button
              type="button"
              variant="outline"
              size="icon"
              aria-label="Decrease font size"
              onClick={() => setFontSize((size) => Math.max(FONT_MIN, size - 1))}
              disabled={fontSize <= FONT_MIN}
            >
              <Minus size={16} aria-hidden="true" />
            </Button>
            <span role="status" aria-label="Font size" className="min-w-10 text-center text-sm">
              {fontSize}px
            </span>
            <Button
              type="button"
              variant="outline"
              size="icon"
              aria-label="Increase font size"
              onClick={() => setFontSize((size) => Math.min(FONT_MAX, size + 1))}
              disabled={fontSize >= FONT_MAX}
            >
              <Plus size={16} aria-hidden="true" />
            </Button>
          </div>
        </div>
      </div>

      <div className="h-[60vh] min-h-[360px] w-full overflow-hidden rounded-lg border border-border">
        <Editor
          height="100%"
          language={language}
          value={content}
          theme={theme}
          options={{
            readOnly: true,
            domReadOnly: true,
            fontSize,
            minimap: { enabled: false },
            scrollBeyondLastLine: false,
            automaticLayout: true,
          }}
        />
      </div>
    </div>
  )
}
