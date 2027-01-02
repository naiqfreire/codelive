package com.codeliveapp.codelive_api.spectator.dto;

public class EditorUpdateRequest {

    private String fileId;
    private String content;

    public EditorUpdateRequest() {
    }

    public String getFileId() {
        return fileId;
    }

    public void setFileId(String fileId) {
        this.fileId = fileId;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
