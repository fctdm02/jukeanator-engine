package com.djt.jukeanator_engine.domain.songlibrary.dto;

public record ChangeAdminPasswordRequest(String accountName, String newPassword) {

  @Override
  public String toString() {
    return "ChangeAdminPasswordRequest [accountName=" + accountName + "]";
  }
}
