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
package smc.smedit.plugins.planet.info;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.Classification;
import java.util.List;
import java.awt.Desktop;
import java.beans.PropertyDescriptor;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.act.plugin.DescribedBeanInfo;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class PluginReportPlugin implements IBlocksPlugin {

    public static final String NAME = "Plugin Report";
    public static final String DESC = "Report on all plugins";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.everywhere(Subtype.EDIT);

    /**
     *
     * @return
     */
    @Override
    public String getName() {
        return NAME;
    }

    /**
     *
     * @return
     */
    @Override
    public String getDescription() {
        return DESC;
    }

    /**
     *
     * @return
     */
    @Override
    public String getAuthor() {
        return AUTH;
    }

    /**
     *
     * @return
     */
    @Override
    public Object newParameterBean() {
        return null;
    }

    /**
     *
     * @param original
     * @param params
     * @param sm
     * @param cb
     */
    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params,
            StarMade sm, IPluginCallback cb) {
    }

    /**
     *
     * @return
     */
    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    /**
     *
     * @param original
     * @param p
     * @param sm
     * @param cb
     * @return
     */
    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original,
            Object p, StarMade sm, IPluginCallback cb) {
        try {
            File repFile;
            repFile = File.createTempFile("smReport", ".htm");
            try (PrintWriter wtr = new PrintWriter(repFile)) {
                wtr.println("<html>");
                wtr.println("<body>");
                reportBlockPlugins(wtr, sm);
                wtr.println("</body>");
                wtr.println("</html>");
            }
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(repFile);
            }
        } catch (IOException e) {
            cb.setError(e);
        }
        return null;
    }

    private void reportBlockPlugins(PrintWriter wtr, StarMade sm) {
        wtr.println("<h1>BLOCK PLUGINS</h1>");
        for (IBlocksPlugin plugin : sm.getBlocksPlugins()) {
            Object params;
            params = plugin.newParameterBean();
            wtr.println("<h3>" + plugin.getName() + "</h3>");
            wtr.println("Author: <b>" + plugin.getAuthor() + "</b><br/>");
            wtr.println("<i>" + plugin.getDescription() + "</i><br/>");
            wtr.println("Classifications:<br/>");
            wtr.println("<table>");
            for (Classification c : plugin.getClassifications()) {
                wtr.println("<tr><td>" + c.type() + "</td><td>- " + c.subtype() + "</td></tr>");
            }
            wtr.println("</table>");
            if (params == null) {
            } else {
                DescribedBeanInfo info;
                info = new DescribedBeanInfo(plugin.newParameterBean());
                if (info.getOrderedProps().size() > 0) {
                    wtr.println("Parameters:<br/>");
                    wtr.println("<table>");
                    for (PropertyDescriptor prop : info.getOrderedProps()) {
                        wtr.println("<tr>");
                        wtr.println("<td>");
                        wtr.println(prop.getName());
                        wtr.println("</td>");
                        wtr.println("<td>");
                        wtr.println(prop.getDisplayName());
                        wtr.println("</td>");
                        wtr.println("<td>");
                        wtr.println(prop.getShortDescription());
                        wtr.println("</td>");
                        wtr.println("<td>");
                        wtr.println(prop.getPropertyType().getSimpleName());
                        wtr.println("</td>");
                        wtr.println("</tr>");
                    }
                    wtr.println("</table>");
                }
            }
            wtr.println("<hr/>");
        }
    }
}
