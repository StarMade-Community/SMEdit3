# Turning a 3D model into a draft

A draft is the grey sketch of points, lines and faces that StarMade's drafting
tools show around a ship as a guide for building. SMEdit can make one from a 3D
model, so you can design a hull in a modelling program and build along it in the
game.

1. Choose **Operations › Import › 3D Model as Draft** and pick an `.obj`, `.wrl`/`.vrml` or
   `.dae` file.
2. Set the options:
    - **Longest Dimension**: how many blocks long the model's longest side becomes.
    - **Detail (%)**: how much of the 8192 corners a draft can have the model may
      use. Lower values give simpler shapes that are easier to edit in the game.
    - **Snap To**: block corners suit hulls; half blocks keep more of a small model.
    - **Up Axis** and **Turn**: use these if the model lies on its back or faces the
      wrong way. The front of a ship points to +Z.
3. The result is a new ship with only a core, and the draft around it. **View ›
   Drafts**, or the Drafts button at the top right of the viewport, shows and
   hides it.
4. Save it with **File › Save As › Blueprint**.

Spawn the blueprint in the game and open the Drafting section of advanced build
mode to edit the draft or build a hull from it.

!!! note
    A model that is the same left and right gives a draft that is too, so the
    game's symmetry planes work on it. Separate parts smaller than one block are
    left out.
