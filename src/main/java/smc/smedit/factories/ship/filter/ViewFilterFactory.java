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
package smc.smedit.factories.ship.filter;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.utils.IntegerUtils;
import smc.smedit.logic.utils.ResourceUtils;
import smc.smedit.logic.utils.ShortUtils;
import smc.smedit.logic.utils.StringUtils;
import smc.smedit.logic.utils.XMLUtils;
import smc.smedit.mods.IStarMadePlugin;
import smc.smedit.mods.IStarMadePluginFactory;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.util.Paths;

import org.w3c.dom.Document;
import org.w3c.dom.Node;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class ViewFilterFactory implements IStarMadePluginFactory {

    private static final Logger log = Logger.getLogger(ViewFilterFactory.class.getName());

    private final List<FilterDefinition> mDefs;
    private final List<IStarMadePlugin> mPlugins;

    public ViewFilterFactory() {
        this.mPlugins = new ArrayList<>();
        this.mDefs = new ArrayList<>();
        loadDefinitions();
        loadPlugins();
    }

    @Override
    public IStarMadePlugin[] getPlugins() {
        return mPlugins.toArray(new IStarMadePlugin[0]);
    }

    private void loadPlugins() {
        for (FilterDefinition fd : mDefs) {
            mPlugins.add(new SelectFilterPlugin(fd));
        }
    }

    private void loadDefinitions() {
        // User override in the plugins dir wins; otherwise the bundled default.
        File file = new File(Paths.getPluginsDirectory(), "view_filters.xml");
        Document xml = null;
        if (file.exists()) {
            xml = XMLUtils.readFile(file);
        } else {
            InputStream is = ResourceUtils.loadSystemResourceStream("view_filters.xml", ViewFilterFactory.class);
            if (is != null) {
                xml = XMLUtils.readStream(is);
            }
        }
        if (xml == null) {
            log.log(Level.WARNING, "view_filters.xml not found; no view-filter plugins loaded");
            return;
        }
        loadDefinitions(xml);
    }

    private void loadDefinitions(Document xml) {
        BlockTypeColors.loadBlockIcons();
        Node fs = XMLUtils.findFirstNode(xml, "filters");
        String baseAuthor = XMLUtils.getAttribute(fs, "author");
        for (Node f : XMLUtils.findNodes(fs, "filter")) {
            String title = XMLUtils.getAttribute(f, "title");
            String desc = XMLUtils.getAttribute(f, "description");
            String author = XMLUtils.getAttribute(f, "author");
            int priority = IntegerUtils.parseInt(XMLUtils.getAttribute(f, "priority"));
            if (StringUtils.isTrivial(author)) {
                author = baseAuthor;
            }
            Set<Short> ids = new HashSet<>();
            // <block type="NAME"/> — an explicit block by StarMade type name (or numeric id).
            for (Node b : XMLUtils.findNodes(f, "block")) {
                String id = XMLUtils.getAttribute(b, "type");
                if (BlockTypeColors.mBlockTypes.containsKey(id)) {
                    ids.add(ShortUtils.parseShort(BlockTypeColors.mBlockTypes.get(id)));
                } else {
                    short val = ShortUtils.parseShort(id);
                    if (val > 0) {
                        ids.add(val);
                    }
                }
            }
            // <category name="NAME"/> — every block whose config category path contains
            // that segment (e.g. "Hulls", "Weapons"), so filters stay concise and never
            // drift as the install's block set changes.
            for (Node c : XMLUtils.findNodes(f, "category")) {
                String cat = XMLUtils.getAttribute(c, "name");
                if (StringUtils.isTrivial(cat)) {
                    continue;
                }
                for (Map.Entry<Short, String[]> e : BlockTypeColors.BLOCK_CATEGORY.entrySet()) {
                    for (String seg : e.getValue()) {
                        if (seg.equalsIgnoreCase(cat)) {
                            ids.add(e.getKey());
                            break;
                        }
                    }
                }
            }
            if (!StringUtils.isTrivial(title)) {
                FilterDefinition def = new FilterDefinition();
                def.setTitle(title);
                def.setDescription(desc);
                def.setAuthor(author);
                def.setPriority(priority);
                def.setBlocks(ids);
                mDefs.add(def);
            }
        }
    }
}
