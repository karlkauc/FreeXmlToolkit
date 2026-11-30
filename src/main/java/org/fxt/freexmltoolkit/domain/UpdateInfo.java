/*
 * FreeXMLToolkit - Universal Toolkit for XML
 * Copyright (c) Karl Kauc 2024.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package org.fxt.freexmltoolkit.domain;

/**
 * Record holding information about an available software update.
 *
 * @param currentVersion  The currently installed version of the application
 * @param latestVersion   The latest available version from GitHub Releases
 * @param releaseName     The name/title of the release
 * @param releaseNotes    The release notes (body) from GitHub, typically in Markdown format
 * @param downloadUrl     The URL to the GitHub release page for downloading
 * @param publishedDate   The date when the release was published
 * @param updateAvailable True if a newer version is available, false otherwise
 * @param failureReason   why a failed check failed, a fixed identifier for usage statistics
 *                        ({@code network}, {@code http_<status>}, {@code empty}, {@code parse});
 *                        null for a successful check, or {@code via_page} for one that read the
 *                        release page because the API refused (rate limit)
 * @param failureMessage  why a failed check failed, in words for the user (proxy, certificate, HTTP status …);
 *                        null when unknown or the check did not fail
 */
public record UpdateInfo(
        String currentVersion,
        String latestVersion,
        String releaseName,
        String releaseNotes,
        String downloadUrl,
        String publishedDate,
        boolean updateAvailable,
        String failureReason,
        String failureMessage
) {
    /** An update info with a failure reason but no message for the user. */
    public UpdateInfo(String currentVersion, String latestVersion, String releaseName, String releaseNotes,
                      String downloadUrl, String publishedDate, boolean updateAvailable, String failureReason) {
        this(currentVersion, latestVersion, releaseName, releaseNotes, downloadUrl, publishedDate,
                updateAvailable, failureReason, null);
    }

    /** An update info without a failure reason. */
    public UpdateInfo(String currentVersion, String latestVersion, String releaseName, String releaseNotes,
                      String downloadUrl, String publishedDate, boolean updateAvailable) {
        this(currentVersion, latestVersion, releaseName, releaseNotes, downloadUrl, publishedDate,
                updateAvailable, null);
    }

    /**
     * Creates an UpdateInfo indicating no update is available.
     *
     * @param currentVersion The current application version
     * @return UpdateInfo with updateAvailable set to false
     */
    public static UpdateInfo noUpdateAvailable(String currentVersion) {
        return new UpdateInfo(currentVersion, currentVersion, null, null, null, null, false);
    }

    /**
     * Creates an UpdateInfo indicating an error occurred during update check.
     *
     * @param currentVersion The current application version
     * @return UpdateInfo with updateAvailable set to false
     */
    public static UpdateInfo errorDuringCheck(String currentVersion) {
        return errorDuringCheck(currentVersion, null);
    }

    /**
     * Creates an UpdateInfo indicating an error occurred during update check.
     *
     * @param currentVersion The current application version
     * @param failureReason  fixed identifier of the failure (see {@link #failureReason()}); nullable
     * @return UpdateInfo with updateAvailable set to false
     */
    public static UpdateInfo errorDuringCheck(String currentVersion, String failureReason) {
        return new UpdateInfo(currentVersion, null, null, null, null, null, false, failureReason);
    }

    /**
     * @param failureMessage why the check failed, in words for the user; nullable
     * @return UpdateInfo of a check that failed
     */
    public static UpdateInfo errorDuringCheck(String currentVersion, String failureReason, String failureMessage) {
        return new UpdateInfo(currentVersion, null, null, null, null, null, false, failureReason, failureMessage);
    }

    /** @return whether the check itself failed (no release was read), as opposed to "no newer version" */
    public boolean checkFailed() {
        return latestVersion == null && failureReason != null;
    }
}
