package jex.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Adds Maven dependencies to pom.xml, below the marker comment that `jex new` puts there. */
final class Pom {

    static final String MARKER = "<!-- jex add puts dependencies below this line -->";

    /** Adds group:artifact:version unless pom.xml already has that group and artifact. */
    static void add(Path pom, String coordinates, boolean testOnly) throws IOException {
        var parts = coordinates.split(":");
        if (parts.length != 3) {
            throw new JexException("Bad Maven coordinates '" + coordinates + "'. Expected group:artifact:version");
        }
        var xml = Files.readString(pom);
        var present = Pattern.compile("<groupId>\\s*" + Pattern.quote(parts[0]) + "\\s*</groupId>\\s*"
                + "<artifactId>\\s*" + Pattern.quote(parts[1]) + "\\s*</artifactId>");
        if (present.matcher(xml).find()) return;

        var dependency = """
                    <dependency>
                      <groupId>%s</groupId>
                      <artifactId>%s</artifactId>
                      <version>%s</version>
                %s    </dependency>
                """.formatted(parts[0], parts[1], parts[2], testOnly ? "      <scope>test</scope>\n" : "");

        var at = xml.indexOf(MARKER);
        if (at < 0) {
            System.out.println("! pom.xml has no jex marker comment. Add this inside <dependencies> yourself:\n" + dependency);
            return;
        }
        var lineEnd = xml.indexOf('\n', at) + 1;
        Files.writeString(pom, xml.substring(0, lineEnd) + dependency + xml.substring(lineEnd));
        System.out.println("    pom.xml: " + coordinates + (testOnly ? " (tests only)" : ""));
    }
}
