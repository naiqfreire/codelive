import { useEffect, useRef, useState, type FormEvent } from "react"
import {
  ArrowsOut,
  FileCode,
  FilePlus,
  Folder,
  FolderPlus,
  PencilSimple,
  Trash,
} from "@phosphor-icons/react"
import { useMutation, useQueryClient } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Field, FieldError, FieldLabel } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import {
  createItem,
  deleteItem,
  moveItem,
  renameItem,
  RoomApiError,
  type WorkspaceItem,
  type WorkspaceItemType,
} from "./roomApi"

type TreeAction =
  | { kind: "create"; itemType: WorkspaceItemType; parentId: string | null }
  | { kind: "rename"; item: WorkspaceItem }
  | { kind: "move"; item: WorkspaceItem }

type WorkspaceTreeProps = {
  code: string
  items: WorkspaceItem[]
  selectedId: string | null
  onSelect: (item: WorkspaceItem) => void
}

function displayName(item: WorkspaceItem): string {
  return item.extension ? `${item.name}.${item.extension}` : item.name
}

function errorMessage(error: unknown): string {
  if (error instanceof RoomApiError) {
    switch (error.code) {
      case "LIMIT_EXCEEDED":
        return "This room has reached the 50-item limit. Delete an item and try again."
      case "NAME_CONFLICT":
        return "An item with that name already exists here. Choose a different name."
      case "INVALID_MOVE":
        return "That move isn't allowed. Pick a different destination folder."
      case "WORKSPACE_ITEM_NOT_FOUND":
        return "That item no longer exists. The tree has been refreshed."
      case "NOT_A_FILE":
        return "Folders don't have editable content."
    }
  }
  return "We couldn't save that change. Check your connection and try again."
}

function isDescendant(items: WorkspaceItem[], candidateId: string, ancestorId: string): boolean {
  let current = items.find((item) => item.id === candidateId)
  while (current?.parentId) {
    if (current.parentId === ancestorId) {
      return true
    }
    current = items.find((item) => item.id === current?.parentId)
  }
  return false
}

function actionTitle(action: TreeAction): string {
  if (action.kind === "create") {
    return action.itemType === "FILE" ? "New file" : "New folder"
  }
  return action.kind === "rename" ? "Rename item" : "Move item"
}

export function WorkspaceTree({ code, items, selectedId, onSelect }: WorkspaceTreeProps) {
  const queryClient = useQueryClient()
  const [action, setAction] = useState<TreeAction | null>(null)
  const [actionName, setActionName] = useState("")
  const [destination, setDestination] = useState("")
  const [actionError, setActionError] = useState<string | null>(null)
  const [treeError, setTreeError] = useState<string | null>(null)
  const [pendingFolderDelete, setPendingFolderDelete] = useState<WorkspaceItem | null>(null)
  const [dialogError, setDialogError] = useState<string | null>(null)
  const formErrorRef = useRef<HTMLDivElement>(null)
  const treeErrorRef = useRef<HTMLDivElement>(null)
  const dialogErrorRef = useRef<HTMLDivElement>(null)

  const invalidateTree = () => queryClient.invalidateQueries({ queryKey: ["workspace", code, "tree"] })

  const actionMutation = useMutation({
    mutationFn: async (input: {
      action: TreeAction
      name: string
      destination: string
    }) => {
      if (input.action.kind === "create") {
        return createItem(code, {
          name: input.name,
          type: input.action.itemType,
          parentId: input.action.parentId,
        })
      }
      if (input.action.kind === "rename") {
        return renameItem(code, input.action.item.id, input.name)
      }
      return moveItem(code, input.action.item.id, input.destination === "" ? null : input.destination)
    },
    onSuccess: (created, input) => {
      setAction(null)
      setActionError(null)
      if (input.action.kind === "create" && input.action.itemType === "FILE") {
        onSelect(created)
      }
      void invalidateTree()
    },
    onError: (error: unknown) => {
      setActionError(errorMessage(error))
      if (error instanceof RoomApiError && error.code === "WORKSPACE_ITEM_NOT_FOUND") {
        void invalidateTree()
      }
    },
  })

  const deleteMutation = useMutation({
    mutationFn: (item: WorkspaceItem) => deleteItem(code, item.id),
    onSuccess: () => {
      setPendingFolderDelete(null)
      setDialogError(null)
      setTreeError(null)
      void invalidateTree()
    },
    onError: (error: unknown) => {
      const message = errorMessage(error)
      if (pendingFolderDelete) {
        setDialogError(message)
      } else {
        setTreeError(message)
      }
    },
  })

  useEffect(() => {
    if (actionError) {
      formErrorRef.current?.focus()
    }
  }, [actionError])

  useEffect(() => {
    if (treeError) {
      treeErrorRef.current?.focus()
    }
  }, [treeError])

  useEffect(() => {
    if (dialogError) {
      dialogErrorRef.current?.focus()
    }
  }, [dialogError])

  const openAction = (next: TreeAction) => {
    setAction(next)
    setActionError(null)
    setTreeError(null)
    if (next.kind === "create") {
      setActionName("")
    } else if (next.kind === "rename") {
      setActionName(displayName(next.item))
    } else {
      setDestination(next.item.parentId ?? "")
    }
  }

  const closeAction = () => {
    setAction(null)
    setActionError(null)
  }

  const submitAction = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!action) {
      return
    }
    setActionError(null)
    const trimmed = actionName.trim()
    if (action.kind !== "move" && !trimmed) {
      setActionError("Enter a name.")
      return
    }
    actionMutation.mutate({ action, name: trimmed, destination })
  }

  const moveDestinations = (item: WorkspaceItem): WorkspaceItem[] =>
    items.filter((candidate) => {
      if (candidate.type !== "FOLDER") {
        return false
      }
      if (candidate.id === item.id) {
        return false
      }
      return item.type !== "FOLDER" || !isDescendant(items, candidate.id, item.id)
    })

  const childrenOf = (parentId: string | null) =>
    items.filter((item) =>
      parentId === null ? item.parentId === null : item.parentId === parentId,
    )

  const renderItems = (parentId: string | null, depth: number) => {
    const children = childrenOf(parentId)
    if (children.length === 0) {
      return null
    }
    return (
      <ul role={depth === 0 ? "tree" : "group"} aria-label={depth === 0 ? "Workspace files" : undefined} className="flex flex-col gap-0.5">
        {children.map((item) => (
          <li
            key={item.id}
            role="treeitem"
            aria-expanded={item.type === "FOLDER" ? true : undefined}
            aria-selected={item.id === selectedId}
            className="flex flex-col"
          >
            <div
              className={`flex min-h-11 flex-wrap items-center gap-1 rounded-md px-2 py-1 ${
                item.id === selectedId ? "bg-muted" : ""
              }`}
              style={{ paddingLeft: `${depth * 14 + 8}px` }}
            >
              {item.type === "FOLDER" ? (
                <Folder size={16} aria-hidden="true" className="shrink-0 text-muted-foreground" />
              ) : (
                <FileCode size={16} aria-hidden="true" className="shrink-0 text-muted-foreground" />
              )}
              {item.type === "FILE" ? (
                <button
                  type="button"
                  onClick={() => onSelect(item)}
                  aria-label={`Open ${displayName(item)}`}
                  className="min-h-11 min-w-0 flex-1 truncate rounded-sm text-left text-sm hover:underline focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none"
                >
                  {displayName(item)}
                </button>
              ) : (
                <span className="min-w-0 flex-1 truncate text-sm font-medium">
                  {displayName(item)}
                </span>
              )}
              <div className="flex items-center">
                {item.type === "FOLDER" ? (
                  <>
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon-sm"
                      aria-label={`New file in ${item.name}`}
                      onClick={() => openAction({ kind: "create", itemType: "FILE", parentId: item.id })}
                    >
                      <FilePlus size={16} aria-hidden="true" />
                    </Button>
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon-sm"
                      aria-label={`New folder in ${item.name}`}
                      onClick={() => openAction({ kind: "create", itemType: "FOLDER", parentId: item.id })}
                    >
                      <FolderPlus size={16} aria-hidden="true" />
                    </Button>
                  </>
                ) : null}
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  aria-label={`Rename ${displayName(item)}`}
                  onClick={() => openAction({ kind: "rename", item })}
                >
                  <PencilSimple size={16} aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  aria-label={`Move ${displayName(item)}`}
                  onClick={() => openAction({ kind: "move", item })}
                >
                  <ArrowsOut size={16} aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  aria-label={`Delete ${displayName(item)}`}
                  onClick={() => {
                    setTreeError(null)
                    if (item.type === "FOLDER") {
                      setDialogError(null)
                      setPendingFolderDelete(item)
                    } else {
                      deleteMutation.mutate(item)
                    }
                  }}
                >
                  <Trash size={16} aria-hidden="true" />
                </Button>
              </div>
            </div>
            {item.type === "FOLDER" ? renderItems(item.id, depth + 1) : null}
          </li>
        ))}
      </ul>
    )
  }

  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap gap-2">
        <Button
          type="button"
          variant="outline"
          onClick={() => openAction({ kind: "create", itemType: "FILE", parentId: null })}
          className="h-11"
        >
          <FilePlus size={18} aria-hidden="true" />
          <span>New file</span>
        </Button>
        <Button
          type="button"
          variant="outline"
          onClick={() => openAction({ kind: "create", itemType: "FOLDER", parentId: null })}
          className="h-11"
        >
          <FolderPlus size={18} aria-hidden="true" />
          <span>New folder</span>
        </Button>
      </div>

      {action ? (
        <form onSubmit={submitAction} noValidate className="flex flex-col gap-3 rounded-lg border border-border p-3">
          <h3 className="text-sm font-semibold">{actionTitle(action)}</h3>

          {actionError ? (
            <Alert ref={formErrorRef} variant="destructive" tabIndex={-1} className="border-destructive/50">
              <AlertDescription className="break-words text-destructive">{actionError}</AlertDescription>
            </Alert>
          ) : null}

          {action.kind === "move" ? (
            <Field>
              <FieldLabel htmlFor="move-destination">Destination folder</FieldLabel>
              <select
                id="move-destination"
                value={destination}
                onChange={(event) => setDestination(event.target.value)}
                className="h-11 w-full rounded-lg border border-input bg-transparent px-3 text-sm outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50"
              >
                <option value="">Root</option>
                {moveDestinations(action.item).map((folder) => (
                  <option key={folder.id} value={folder.id}>
                    {folder.name}
                  </option>
                ))}
              </select>
            </Field>
          ) : (
            <Field data-invalid={actionError === "Enter a name."}>
              <FieldLabel htmlFor="workspace-item-name">
                {action.kind === "rename" ? "New name" : "Name"}
              </FieldLabel>
              <Input
                id="workspace-item-name"
                value={actionName}
                onChange={(event) => setActionName(event.target.value)}
                aria-invalid={actionError === "Enter a name."}
                className="h-11"
              />
              {actionError === "Enter a name." ? (
                <FieldError id="workspace-item-name-error">Enter a name.</FieldError>
              ) : null}
            </Field>
          )}

          <div className="flex flex-wrap gap-2">
            <Button
              type="submit"
              disabled={actionMutation.isPending}
              aria-busy={actionMutation.isPending}
              className="h-11"
            >
              {action.kind === "create"
                ? action.itemType === "FILE"
                  ? "Create file"
                  : "Create folder"
                : action.kind === "rename"
                  ? "Rename"
                  : "Move"}
            </Button>
            <Button type="button" variant="outline" onClick={closeAction} className="h-11">
              Cancel
            </Button>
          </div>
        </form>
      ) : null}

      {treeError ? (
        <Alert ref={treeErrorRef} variant="destructive" tabIndex={-1} className="border-destructive/50">
          <AlertDescription className="break-words text-destructive">{treeError}</AlertDescription>
        </Alert>
      ) : null}

      {items.length === 0 ? (
        <p className="text-sm break-words text-muted-foreground">
          No files or folders yet. Create one to get started.
        </p>
      ) : (
        renderItems(null, 0)
      )}

      <Dialog
        open={pendingFolderDelete !== null}
        onOpenChange={(open) => {
          if (!open && !deleteMutation.isPending) {
            setPendingFolderDelete(null)
            setDialogError(null)
          }
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Delete folder?</DialogTitle>
            <DialogDescription className="break-words">
              {pendingFolderDelete
                ? `"${pendingFolderDelete.name}" and everything inside it will be permanently deleted. This cannot be undone.`
                : ""}
            </DialogDescription>
          </DialogHeader>

          {dialogError ? (
            <Alert ref={dialogErrorRef} variant="destructive" tabIndex={-1} className="border-destructive/50">
              <AlertDescription className="break-words text-destructive">{dialogError}</AlertDescription>
            </Alert>
          ) : null}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => setPendingFolderDelete(null)}
              disabled={deleteMutation.isPending}
              className="h-11"
            >
              Cancel
            </Button>
            <Button
              type="button"
              variant="destructive"
              onClick={() => {
                if (pendingFolderDelete) {
                  deleteMutation.mutate(pendingFolderDelete)
                }
              }}
              disabled={deleteMutation.isPending}
              aria-busy={deleteMutation.isPending}
              className="h-11"
            >
              {deleteMutation.isPending ? "Deleting…" : "Delete folder"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
