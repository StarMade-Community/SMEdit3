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
package smc.smedit.plugins.ship.move;

import smc.smedit.ui.act.plugin.Description;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@Description(displayName = "Move Core")
public class MoveParameters {

    @Description(displayName = "Starboard/Port", shortDescription = "How far along X axis", priority = 10)
    private int mXMove;
    @Description(displayName = "Dorsal/Ventral", shortDescription = "How far along Y axis", priority = 11)
    private int mYMove;
    @Description(displayName = "Fore/Aft", shortDescription = "How far along Z axis", priority = 12)
    private int mZMove;

    @Description(displayName = "X Placement",
            shortDescription = "Offset uses Starboard/Port; otherwise put the core there across the hull's width", priority = 20)
    private int mXPlace;
    @Description(displayName = "Y Placement",
            shortDescription = "Offset uses Dorsal/Ventral; otherwise put the core there along the hull's height", priority = 21)
    private int mYPlace;
    @Description(displayName = "Z Placement",
            shortDescription = "Offset uses Fore/Aft; otherwise put the core there along the hull's length", priority = 22)
    private int mZPlace;

    public MoveParameters() {
        mXMove = 0;
        mYMove = 0;
        mZMove = 0;
    }

    public int getXMove() {
        return mXMove;
    }

    public void setXMove(int xMove) {
        mXMove = xMove;
    }

    public int getYMove() {
        return mYMove;
    }

    public void setYMove(int yMove) {
        mYMove = yMove;
    }

    public int getZMove() {
        return mZMove;
    }

    public void setZMove(int zMove) {
        mZMove = zMove;
    }

    /** {@link #OFFSET}, or 1 + a {@link smc.smedit.plugins.ship.imp.CorePlacement} ordinal. */
    public int getXPlace() {
        return mXPlace;
    }

    public void setXPlace(int xPlace) {
        mXPlace = xPlace;
    }

    public int getYPlace() {
        return mYPlace;
    }

    public void setYPlace(int yPlace) {
        mYPlace = yPlace;
    }

    public int getZPlace() {
        return mZPlace;
    }

    public void setZPlace(int zPlace) {
        mZPlace = zPlace;
    }

    /** Placement value meaning "move by the typed offset". */
    public static final int OFFSET = 0;
}
