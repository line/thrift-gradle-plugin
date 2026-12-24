/*
 * Copyright 2023 LINE Corporation
 *
 * LINE Corporation licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */

package com.linecorp.thrift.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Collections;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class ThriftPluginTest {
    @TempDir
    Path projectDir;

    private Path buildFile;

    private String thriftPathExpression;

    @BeforeEach
    public void setup() throws Exception {
        buildFile = projectDir.resolve("build.gradle");
        Files.write(buildFile,
                    Collections.singletonList(
                            "    plugins { \n" +
                            "        id \"java\" \n" +
                            "        id \"com.linecorp.thrift-gradle-plugin\" \n" +
                            "        id \"com.google.osdetector\" version \"1.7.3\" \n" +
                            "    }\n" +
                            "     repositories {\n" +
                            "         mavenCentral()\n" +
                            "     }\n" +
                            "     dependencies {\n" +
                            "        implementation 'javax.annotation:javax.annotation-api:1.3.2'\n" +
                            "        implementation 'org.slf4j:slf4j-api:2.0.7'\n" +
                            "        implementation 'org.apache.thrift:libthrift:0.17.0'\n" +
                            "    }"),
                    StandardOpenOption.CREATE);

        thriftPathExpression = Paths.get("lib/thrift/0.17.0").toAbsolutePath() +
                               "/thrift.${osdetector.classifier}";
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateNonJavaWithoutJavaPlugin(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    plugins { \n" +
                            "        id \"com.linecorp.thrift-gradle-plugin\" \n" +
                            "        id \"com.google.osdetector\" version \"1.7.3\" \n" +
                            "    }\n" +
                            "     repositories {\n" +
                            "         mavenCentral()\n" +
                            "    }"),
                    StandardOpenOption.TRUNCATE_EXISTING);

        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"src/main/thrift\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn true\n" +
                            "        strict true\n" +
                            "        verbose true\n" +
                            "        recurse true\n" +
                            "        debug true\n" +
                            "        generator 'perl'\n" +
                            "        generator 'html'\n" +
                            "        generator 'json'\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileThrift", "--info")
                                               .withPluginClasspath()
                                               .build();
        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);

        assertThat(gradle.getOutput()).contains(
                "-o " +
                projectDir.toFile().getCanonicalPath() +
                "/build/generated-sources/thrift --gen perl --gen html --gen json" +
                " -r -nowarn -strict -v -debug " +
                projectDir.toFile().getCanonicalPath() +
                "/src/main/thrift/test.thrift"
        );
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-html"))
                .isDirectoryContaining(path -> "index.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "test.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "style.css".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-perl"))
                .isDirectoryContaining(path -> "Constants.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "Types.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "TestService.pm".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-json/test.json")).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaWithSimpleConfig(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains("-o " + projectDir.toFile().getCanonicalPath());
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateWithConfigurationCache(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        GradleRunner.create()
                    .withProjectDir(projectDir.toFile())
                    .withGradleVersion(version)
                    .withArguments("--configuration-cache", "compileJava", "--info")
                    .withPluginClasspath()
                    .build();

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("--configuration-cache", "compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.getOutput()).contains("Reusing configuration cache.");
    }

    @ParameterizedTest
    @ValueSource(strings = { "java", "json" })
    public void restoreGeneratedOutputsInAnotherCheckout(String generator) throws Exception {
        final Path source = copyFile(Paths.get("src/test/resources/test.thrift"),
                                     projectDir.resolve("src/main/thrift"));
        final String options = "java".equals(generator) ? ", 'generated_annotations=undated'" : "";
        Files.write(buildFile, Collections.singletonList(
                "compileThrift {\n" +
                "    thriftExecutableFile.set(file(\"" + thriftPathExpression + "\"))\n" +
                "    autoDetectPlugin false\n" +
                "    recurse true\n" +
                "    generator '" + generator + "'" + options + "\n" +
                "}\n"), StandardOpenOption.APPEND);

        final Path settings = projectDir.resolve("settings.gradle");
        final String cacheUri = projectDir.resolve("cache").toUri().toString();
        Files.write(settings, Collections.singletonList(
                "buildCache { local { directory = file(new URI('" + cacheUri + "')) } }"));

        final GradleRunner original = cacheRunner(projectDir);
        assertThat(original.build().task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        final BuildResult warm = original.build();
        assertThat(warm.getOutput()).contains("Reusing configuration cache.");
        assertThat(warm.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);

        final Path relocated = Files.createDirectory(projectDir.resolve("relocated"));
        copyFile(buildFile, relocated);
        copyFile(settings, relocated);
        final Path relocatedSource = copyFile(source, relocated.resolve("src/main/thrift"));
        final GradleRunner relocatedRunner = cacheRunner(relocated);
        final BuildResult restored = relocatedRunner.build();
        assertThat(restored.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.FROM_CACHE);

        final String generated = "java".equals(generator) ?
                                 "gen-java/com/linecorp/thrift/plugin/test/TestStruct.java"
                                 : "gen-json/test.json";
        final String output = "build/generated-sources/thrift/" + generated;
        assertThat(relocated.resolve(output)).hasSameBinaryContentAs(projectDir.resolve(output));

        Files.write(relocatedSource, Collections.singletonList("struct Replacement { 1: string value }"));
        assertThat(relocatedRunner.build().task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        if ("java".equals(generator)) {
            assertThat(relocated.resolve(output)).doesNotExist();
            assertThat(relocated.resolve("build/generated-sources/thrift/gen-java/Replacement.java")).exists();
        } else {
            assertThat(relocated.resolve(output)).content()
                                                 .contains("Replacement")
                                                 .doesNotContain("TestStruct");
        }
    }

    @Test
    public void rejectsIncludeOutsideCacheableSources() throws Exception {
        final Path outside = Files.write(projectDir.resolve("outside.thrift"),
                                         Collections.singletonList("struct Outside { 1: string value }"));
        final Path sources = Files.createDirectories(projectDir.resolve("src/main/thrift"));
        Files.write(sources.resolve("test.thrift"), Collections.singletonList(
                "include \"" + outside.toUri().getPath() + "\"\nstruct Inside { 1: outside.Outside value }"));
        Files.write(buildFile, Collections.singletonList(
                "compileThrift {\n" +
                "    thriftExecutableFile.set(file(\"" + thriftPathExpression + "\"))\n" +
                "    autoDetectPlugin false\n" +
                "    generator 'json'\n" +
                "}\n"), StandardOpenOption.APPEND);

        assertThat(cacheRunner(projectDir).buildAndFail().getOutput())
                .contains("Thrift compilation read outside the declared source directory");
    }

    private GradleRunner cacheRunner(Path directory) {
        return GradleRunner.create()
                           .withProjectDir(directory.toFile())
                           .withPluginClasspath()
                           .withArguments("compileThrift", "--configuration-cache", "--build-cache");
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void disableAutoDetectPlugin(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        autoDetectPlugin false \n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift")).isNull();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).doesNotExist();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).doesNotExist();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaChangeOutputDirectory(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated/thrift\")\n" +
                            "        createGenFolder false\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains("-out " + projectDir.toFile().getCanonicalPath());
        assertThat(projectDir.resolve("build/generated/thrift")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated/thrift")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaUsingDifferentSourceDirectory(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("thrift"));

        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"thrift\"\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains("-o " + projectDir.toFile().getCanonicalPath());
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaMultipleSourceDirectory(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("thrift1"));
        copyFile(Paths.get("src/test/resources/test2.thrift"), projectDir.resolve("thrift2"));

        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceItems layout.projectDirectory.dir(\"thrift1\"), " +
                            "layout.projectDirectory.dir(\"thrift2\")\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains("-o " + projectDir.toFile().getCanonicalPath());
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService2.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.class")
        ).exists();
        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestService2.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaMultipleSourceItem(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("thrift1"));
        copyFile(Paths.get("src/test/resources/test2.thrift"), projectDir.resolve("thrift2"));

        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceItems layout.projectDirectory.file(\"thrift1/test.thrift\"), " +
                            "layout.projectDirectory.dir(\"thrift2\")\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains("-o " + projectDir.toFile().getCanonicalPath());
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService2.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.class")
        ).exists();
        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestService2.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJava(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"src/main/thrift\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn true\n" +
                            "        strict true\n" +
                            "        verbose true\n" +
                            "        recurse true\n" +
                            "        debug true\n" +
                            "        generator 'java'\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains(
                "-o " +
                projectDir.toFile().getCanonicalPath() +
                "/build/generated-sources/thrift --gen java" +
                " -r -nowarn -strict -v -debug " +
                projectDir.toFile().getCanonicalPath() +
                "/src/main/thrift/test.thrift"
        );
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateJavaUsingLazyPropertyApi(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable = \"" + thriftPathExpression + "\"\n" +
                            "        sourceItems.from(layout.projectDirectory.dir(\"src/main/thrift\"))\n" +
                            "        outputDir = layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn = true\n" +
                            "        strict = true\n" +
                            "        verbose = true\n" +
                            "        recurse = true\n" +
                            "        debug = true\n" +
                            "        generators.put('java', '')\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains(
                "-o " +
                projectDir.toFile().getCanonicalPath() +
                "/build/generated-sources/thrift --gen java" +
                " -r -nowarn -strict -v -debug " +
                projectDir.toFile().getCanonicalPath() +
                "/src/main/thrift/test.thrift"
        );
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestService.java")
        ).exists();
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-java")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.java")
        ).exists();

        assertThat(projectDir.resolve("build/classes/java/main")
                             .resolve("com/linecorp/thrift/plugin/test/TestStruct.class")
        ).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateNonJava(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"src/main/thrift\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn true\n" +
                            "        strict true\n" +
                            "        verbose true\n" +
                            "        recurse true\n" +
                            "        debug true\n" +
                            "        generator 'perl'\n" +
                            "        generator 'html'\n" +
                            "        generator 'json'\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileJava", "--info")
                                               .withPluginClasspath()
                                               .build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).contains(
                "-o " +
                projectDir.toFile().getCanonicalPath() +
                "/build/generated-sources/thrift --gen java --gen perl --gen html --gen json" +
                " -r -nowarn -strict -v -debug " +
                projectDir.toFile().getCanonicalPath() +
                "/src/main/thrift/test.thrift"
        );
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-html"))
                .isDirectoryContaining(path -> "index.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "test.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "style.css".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-perl"))
                .isDirectoryContaining(path -> "Constants.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "Types.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "TestService.pm".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-json/test.json")).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void generateNonJavaWithoutJavaFile(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"src/main/thrift\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn true\n" +
                            "        strict true\n" +
                            "        verbose true\n" +
                            "        recurse true\n" +
                            "        debug true\n" +
                            "        autoDetectPlugin false\n" +
                            "        generator 'perl'\n" +
                            "        generator 'html'\n" +
                            "        generator 'json'\n" +
                            "    }\n"),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = GradleRunner.create()
                                               .withProjectDir(projectDir.toFile())
                                               .withGradleVersion(version)
                                               .withArguments("compileThrift", "--info")
                                               .withPluginClasspath()
                                               .build();
        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);

        assertThat(gradle.getOutput()).contains(
                "-o " +
                projectDir.toFile().getCanonicalPath() +
                "/build/generated-sources/thrift --gen perl --gen html --gen json" +
                " -r -nowarn -strict -v -debug " +
                projectDir.toFile().getCanonicalPath() +
                "/src/main/thrift/test.thrift"
        );
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-html"))
                .isDirectoryContaining(path -> "index.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "test.html".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "style.css".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-perl"))
                .isDirectoryContaining(path -> "Constants.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "Types.pm".equals(path.getFileName().toString()))
                .isDirectoryContaining(path -> "TestService.pm".equals(path.getFileName().toString()));
        assertThat(projectDir.resolve("build/generated-sources/thrift/gen-json/test.json")).exists();
    }

    @ParameterizedTest
    @ValueSource(strings = { "7.6", "8.0", "8.1" })
    public void incremental(String version) throws Exception {
        copyFile(Paths.get("src/test/resources/test.thrift"), projectDir.resolve("src/main/thrift"));
        Files.write(buildFile,
                    Collections.singletonList(
                            "    import com.linecorp.thrift.plugin.CompileThrift\n" +
                            "    compileThrift {\n" +
                            "        thriftExecutable \"" + thriftPathExpression + "\"\n" +
                            "        sourceDir \"src/main/thrift\"\n" +
                            "        outputDir layout.buildDirectory.dir(\"generated-sources/thrift\")\n" +
                            "        nowarn true\n" +
                            "        strict true\n" +
                            "        verbose true\n" +
                            "        recurse true\n" +
                            "        debug true\n" +
                            "        createGenFolder false\n" +
                            "        generator 'java'\n" +
                            "    }\n"
                    ),
                    StandardOpenOption.APPEND);

        final Path copiedFile =
                copyFile(Paths.get("src/test/resources/test2.thrift"), projectDir.resolve("src/main/thrift"));

        final GradleRunner runner = GradleRunner.create()
                                                .withProjectDir(projectDir.toFile())
                                                .withGradleVersion(version)
                                                .withArguments("compileThrift", "--info")
                                                .withPluginClasspath();
        runner.build();

        Files.write(copiedFile,
                    Collections.singletonList(
                            "    struct TestStruct3 {\n" +
                            "        1:required i32 num = 0,\n" +
                            "    }\n"
                    ),
                    StandardOpenOption.APPEND);

        final BuildResult gradle = runner.build();

        assertThat(gradle.task(":compileThrift").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(gradle.getOutput()).doesNotContain("test.thrift");
        assertThat(gradle.getOutput()).contains("test2.thrift");
    }

    private Path copyFile(Path source, Path targetDirectory) throws IOException {
        Files.createDirectories(targetDirectory);
        return Files.copy(source, targetDirectory.resolve(source.getFileName()));
    }
}
