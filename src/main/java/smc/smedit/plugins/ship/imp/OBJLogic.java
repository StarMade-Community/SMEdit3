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
package smc.smedit.plugins.ship.imp;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;

import smc.smedit.logic.utils.FloatUtils;
import smc.smedit.vecmath.Color3f;
import smc.smedit.vecmath.Point2f;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.ext.Hull3f;
import smc.smedit.vecmath.ext.Triangle3f;
import smc.smedit.vecmath.logic.Point3fLogic;
import smc.smedit.vecmath.logic.ext.Triangle3fLogic;


public class OBJLogic {

    private static final Logger log = Logger.getLogger(OBJLogic.class.getName());

    public static Hull3f readFile(String objFileName) throws IOException {
        File objFile;
        objFile = new File(objFileName);
        Hull3f hull;
        try (BufferedReader rdr = new BufferedReader(new FileReader(objFile))) {
            hull = new Hull3f();
            List<Point3f> verts;
            verts = new ArrayList<>();
            List<Point2f> textures;
            textures = new ArrayList<>();
            Map<String, OBJMaterial> materials;
            materials = new HashMap<>();
            OBJMaterial material;
            material = null;
            for (;;) {
                String inbuf;
                inbuf = rdr.readLine();
                if (inbuf == null) {
                    break;
                }
                inbuf = inbuf.trim();
                if (inbuf.startsWith("v ") || inbuf.startsWith("v\t")) {   // vertex
                    // x y z, optionally followed by w and/or vertex colors
                    String[] tok = inbuf.split("\\s+");
                    if (tok.length < 4) {
                        log.log(Level.WARNING, "Unrecognized vertex line '" + inbuf + "'");
                        verts.add(null); // keep later indices aligned; faces using it are dropped
                        continue;
                    }
                    Point3f v;
                    v = new Point3f();
                    v.x = Float.parseFloat(tok[1]);
                    v.y = Float.parseFloat(tok[2]);
                    v.z = Float.parseFloat(tok[3]);
                    verts.add(v);
                } else if (inbuf.startsWith("vt ") || inbuf.startsWith("vt\t")) {   // vertex texture
                    // u [v [w]]
                    String[] tok = inbuf.split("\\s+");
                    Point2f v;
                    v = new Point2f();
                    if (tok.length < 2) {
                        log.log(Level.WARNING, "Unrecognized vertex texture line '" + inbuf + "'");
                    } else {
                        v.x = Float.parseFloat(tok[1]);
                        if (tok.length > 2) {
                            v.y = Float.parseFloat(tok[2]);
                        }
                    }
                    textures.add(v);
                } else if (inbuf.startsWith("f ") || inbuf.startsWith("f\t")) {   // poly
                    List<Point3f> points;
                    points = new ArrayList<>();
                    List<Point2f> uvs;
                    uvs = new ArrayList<>();
                    String[] tok = inbuf.split("\\s+");
                    for (int i = 1; i < tok.length; i++) {
                        // v, v/vt, v//vn or v/vt/vn. Split (rather than tokenize) so the
                        // empty vt field in "v//vn" isn't mistaken for the normal index.
                        String[] ref = tok[i].split("/", -1);
                        Point3f p = resolve(verts, ref[0]);
                        if (p == null) {
                            // Fanning the remaining vertices would import a different shape,
                            // so the whole face goes.
                            log.log(Level.WARNING, "Bad vertex reference '" + tok[i] + "'; skipping face '"
                                    + inbuf + "'");
                            points.clear();
                            break;
                        }
                        points.add(p);
                        Point2f uv = ref.length > 1 ? resolve(textures, ref[1]) : null;
                        if (uv != null) {
                            uvs.add(uv);
                        }
                    }
                    if (uvs.size() != points.size()) {
                        uvs.clear(); // no (or incomplete) texture coordinates on this face
                    }
                    for (int third = 2; third < points.size(); third++) {
                        Triangle3f tri;
                        tri = new Triangle3f();
                        tri.setA(points.get(0));
                        tri.setB(points.get(third - 1));
                        tri.setC(points.get(third));
                        if (material != null && material.getKD() != null) {
                            // Diffuse color; used as the source color unless the
                            // triangle also has a texture (colorFor prefers texture).
                            tri.setColor(new Color3f(material.getKD()));
                        }
                        if ((uvs.size() > 0) && (material != null)) {
                            tri.setAUV(uvs.get(0));
                            tri.setBUV(uvs.get(third - 1));
                            tri.setCUV(uvs.get(third));
                            ensureImage(material);
                            tri.setTexture(material.getMapKDImage());
                        }
                        if (!Triangle3fLogic.isDegenerate(tri)) {
                            hull.getTriangles().add(tri);
                        }
                    }
                } else if (inbuf.startsWith("mtllib ")) {
                    File mtlFile;
                    mtlFile = new File(objFile.getParentFile(), inbuf.substring(7).trim());
                    readMTLFile(mtlFile, materials);
                } else if (inbuf.startsWith("usemtl ")) {
                    material = materials.get(inbuf.substring(7).trim());
                }
            }
        }
        return hull;
    }

    /** Looks up a 1-based (or negative, relative-to-end) OBJ index; null if absent or out of range. */
    private static <T> T resolve(List<T> list, String ref) {
        if (ref.isEmpty()) {
            return null;
        }
        int idx;
        try {
            idx = Integer.parseInt(ref);
        } catch (NumberFormatException e) {
            return null;
        }
        idx = (idx < 0) ? list.size() + idx : idx - 1;
        return (idx >= 0 && idx < list.size()) ? list.get(idx) : null;
    }

    private static void ensureImage(OBJMaterial material) {
        if (material.getMapKDImage() != null) {
            return;
        }
        if (material.getMapKD() == null) {
            return;
        }
        try {
            BufferedImage img;
            img = ImageIO.read(material.getMapKD());
            material.setMapKDImage(img);
        } catch (IOException e) {
            log.log(Level.WARNING, "Image IO failed!", e);
            material.setMapKD(null); // null out so we don't retry
        }
    }

    private static void readMTLFile(File mtlFile, Map<String, OBJMaterial> materials) {
        if (!mtlFile.exists()) {
            return; // gracefully degrade
        }
        try {
            OBJMaterial mtl = null;
            try (BufferedReader rdr = new BufferedReader(new FileReader(mtlFile))) {
                for (;;) {
                    String inbuf = rdr.readLine();
                    if (inbuf == null) {
                        break;
                    }
                    if (inbuf.startsWith("newmtl ")) {
                        mtl = new OBJMaterial();
                        mtl.setName(inbuf.substring(7).trim());
                        materials.put(mtl.getName(), mtl);
                    } else if (inbuf.startsWith("Ns ")) {
                        if (mtl != null) {
                            mtl.setNS(FloatUtils.parseFloat(inbuf.substring(3).trim()));
                        }
                    } else if (inbuf.startsWith("Ni ")) {
                        if (mtl != null) {
                            mtl.setNi(FloatUtils.parseFloat(inbuf.substring(3).trim()));
                        }
                    } else if (inbuf.startsWith("D ")) {
                        if (mtl != null) {
                            mtl.setD(FloatUtils.parseFloat(inbuf.substring(2).trim()));
                        }
                    } else if (inbuf.startsWith("illum ")) {
                        if (mtl != null) {
                            mtl.setIllum(FloatUtils.parseFloat(inbuf.substring(6).trim()));
                        }
                    } else if (inbuf.startsWith("Ka ")) {
                        if (mtl != null) {
                            mtl.setKA(Point3fLogic.fromString(inbuf.substring(3).trim()));
                        }
                    } else if (inbuf.startsWith("Kd ")) {
                        if (mtl != null) {
                            mtl.setKD(Point3fLogic.fromString(inbuf.substring(3).trim()));
                        }
                    } else if (inbuf.startsWith("Ks ")) {
                        if (mtl != null) {
                            mtl.setKS(Point3fLogic.fromString(inbuf.substring(3).trim()));
                        }
                    } else if (inbuf.startsWith("map_Kd ")) {
                        if (mtl != null) {
                            File mapFile = new File(mtlFile.getParentFile(), inbuf.substring(7).trim());
                            if (mapFile.exists()) {
                                mtl.setMapKD(mapFile);
                            }
                        }
                    }
                }
            }
        } catch (IOException e) {
            log.log(Level.WARNING, "Buffered Reader failed!", e);
        }
    }

}
