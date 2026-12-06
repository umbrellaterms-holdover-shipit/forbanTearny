# forbanTearny Java Playground

Open the java/ directory in IntelliJ IDEA as one project. Select your already installed JDK (17 or newer) in Project Structure. Choose Playground, File Byte Explorer, or Byte Material Test from the run dropdown. No libraries, package manager, Python interpreter or network needed for Build 2.

File Byte Explorer starts with a synthetic 4096-byte sample made of repeated words, sequential bytes and zeros. Open an explicitly selected file up to 16 MiB, drag the offset slider, change the window length and toggle window versus whole-file histogram. Hover the plot for exact counts. The lower pane displays hexadecimal offsets, bytes and printable ASCII. Sample resets the toy. Files are read locally, never executed or changed. The histogram counts unsigned byte values; ASCII is a preview, not Unicode decoding.

Reusable operations live in src/capabilities/ByteMaterial.java. Each toy has its own main class; the launcher is optional. Run Byte Material Test in IDEA for the core regression. Linux verification: javac --release 17 -d out src/capabilities/*.java src/toys/*.java src/Playground.java tests/*.java then java -cp out ByteMaterialTest. Windows GUI and IDEA configuration require local confirmation. No release ZIP created.
