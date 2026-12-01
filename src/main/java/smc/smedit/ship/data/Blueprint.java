/**
 * Copyright 2014 
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.ship.data;

import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.vecmath.Point3i;

public class Blueprint {

    private String mName;
    private Header mHeader;
    private Logic mLogic;
    private BlueprintMeta mMeta;
    private Smbp5Logic.EntityKind mKind;
    /** Rail-docked children read from this blueprint's ATTACHED_n folders (each named after its folder). */
    private final List<Blueprint> mChildren = new ArrayList<>();
    private Map<Point3i, Data> mData;
    /** Version byte of the DATA files as read (see Smd3Logic#fileVersion); -1 if unknown. */
    private int mFormatVersion = -1;

    public Blueprint() {
        mData = new HashMap<>();
    }

    public String getName() {
        return mName;
    }

    public void setName(String name) {
        mName = name;
    }

    public Header getHeader() {
        return mHeader;
    }

    public void setHeader(Header header) {
        mHeader = header;
    }

    public Logic getLogic() {
        return mLogic;
    }

    public void setLogic(Logic logic) {
        mLogic = logic;
    }

    public BlueprintMeta getMeta() {
        return mMeta;
    }

    public void setMeta(BlueprintMeta meta) {
        mMeta = meta;
    }

    public List<Blueprint> getChildren() {
        return mChildren;
    }

    /** Type/classification from header.smbph, or null when it couldn't be read. */
    public Smbp5Logic.EntityKind getKind() {
        return mKind;
    }

    public void setKind(Smbp5Logic.EntityKind kind) {
        mKind = kind;
    }

    public int getFormatVersion() {
        return mFormatVersion;
    }

    public void setFormatVersion(int formatVersion) {
        mFormatVersion = formatVersion;
    }

    public Map<Point3i, Data> getData() {
        return mData;
    }

    public void setData(Map<Point3i, Data> data) {
        mData = data;
    }
}
