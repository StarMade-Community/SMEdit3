/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package smc.smedit.util;

import java.io.File;
import java.util.ArrayList;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles the configuration of the main app layout and logic start up
 *
 * @author Robert Barefoot for SMEdit - version 1.0
 */
public class GlobalConfiguration {

    public static final String NAME = "SMEdit";
    /** From the jar manifest (set by Gradle from -PreleaseVersion); "dev" when run from classes. */
    public static final String VERSION = Objects.requireNonNullElse(
            GlobalConfiguration.class.getPackage().getImplementationVersion(), "dev");
    private static final Logger log = Logger.getLogger(GlobalConfiguration.class.getName());

    public static void createDirectories() {
        ArrayList<String> dirs;
        dirs = new ArrayList<>(11);
        dirs.add(Paths.getHomeDirectory());
        dirs.add(Paths.getResourceDirectory());
        dirs.add(Paths.getIconDirectory());
        dirs.add(Paths.getLogsDirectory());
        dirs.add(Paths.getScreenshotsDirectory());
        dirs.add(Paths.getPluginsDirectory());
        dirs.add(Paths.getShapeLibraryDirectory());
        dirs.add(Paths.getCacheDirectory());
        dirs.add(Paths.getSettingsDirectory());
        // NOTE: deliberately not creating a blueprint folder here — the old code
        // created an empty "Omen-Navy-Class" blueprint in the install's
        // blueprints-default, which then loaded as a broken default ship.
        for (String name : dirs) {
            File dir = new File(name);
            if (!dir.exists() && !dir.mkdirs()) {
                log.log(Level.WARNING, "Could not create application directory: {0}", dir);
            }
        }
    }
}
