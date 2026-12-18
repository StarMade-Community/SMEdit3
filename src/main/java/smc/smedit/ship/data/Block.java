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

import smc.smedit.ui.BlockTypeColors;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public final class Block {

    private short mBlockID;
    private byte mOrientation;
    /** -1 = unset; fall back to the block-type default in {@link #getHitPoints()}. */
    private short mHitPoints = -1;
    private boolean mActive;
    /** StarMade v7 "extra" bits (26–31): ore-resource index etc. Carried through verbatim. */
    private byte mExtra;

    public Block() {
    }

    /** A new block of type {@code id}, switched on if it's activatable (as the game places it: doors closed, lights lit). */
    public Block(short id) {
        this();
        setBlockID(id);
    }

    public Block(Block b) {
        mBlockID = b.mBlockID;
        mOrientation = b.mOrientation;
        mHitPoints = b.mHitPoints;
        mActive = b.mActive;
        mExtra = b.mExtra;
    }

    public short getBlockID() {
        return mBlockID;
    }

    /**
     * Sets the type. Turning a block into an activatable one (door, light, logic, …) switches it on,
     * the game's placement default; otherwise a door made here would be saved open. Loaders set
     * the stored active bit after the type, so this never overrides what a file says.
     */
    public void setBlockID(short blockID) {
        if (blockID != mBlockID && BlockTypeColors.canActivate(blockID)
                && !BlockTypeColors.canActivate(mBlockID)) {
            mActive = true;
        }
        mBlockID = blockID;
    }

    public boolean isActive() {
        return mActive;
    }

    public void setActive(boolean active) {
        mActive = active;
    }

    public short getHitPoints() {
        if (mHitPoints >= 0) {
            return mHitPoints;
        }
        if (BlockTypeColors.BLOCK_HITPOINTS.containsKey(mBlockID)) {
            return BlockTypeColors.BLOCK_HITPOINTS.get(mBlockID);
        } else {
            return 100;
        }
    }

    /** The hit points as stored: -1 when unset (then {@link #getHitPoints} gives the type's default). */
    public short getStoredHitPoints() {
        return mHitPoints;
    }

    public void setHitPoints(short hitPoints) {
        mHitPoints = hitPoints;
    }

    public short getOrientation() {
        return mOrientation;
    }

    public void setOrientation(short orientation) {
        mOrientation = (byte) orientation;
    }

    public byte getExtra() {
        return mExtra;
    }

    public void setExtra(byte extra) {
        mExtra = extra;
    }
}
