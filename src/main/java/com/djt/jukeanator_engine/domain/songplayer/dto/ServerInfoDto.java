package com.djt.jukeanator_engine.domain.songplayer.dto;

/**
 * What the Web/Mobile UI needs to know about a server it is pointed at (Settings &gt; Private
 * Server URL), from {@code GET /api/server-info}.
 *
 * @param appMode {@code standalone}, {@code slave} or {@code master}
 * @param licenseType the effective license's marketing name (e.g. {@code Professional}), or null
 *        on master, which has no license
 * @param webInterface true when the license includes the Web/Mobile interface
 * @param streamToDevice true when Stream to Device can be used on this server now: a Professional
 *        license, not master, and turned on by the administrator
 * @param streamToDeviceLicensed true when the license allows Stream to Device, whether or not the
 *        administrator has turned it on (so the app can say it has not been enabled)
 * @param sameMachine true when the request came from the computer this server runs on
 */
public record ServerInfoDto(
    String appMode,
    String licenseType,
    boolean webInterface,
    boolean streamToDevice,
    boolean streamToDeviceLicensed,
    boolean sameMachine) {
}
