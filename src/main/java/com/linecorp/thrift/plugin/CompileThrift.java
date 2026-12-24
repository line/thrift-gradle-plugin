/*
 * Based on jruyi/thrift-gradle-plugin/src/main/groovy/org/jruyi/gradle/thrift/plugin/CompileThrift.groovy
 * Modified 2023 LINE Corporation
 *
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.codehaus.groovy.runtime.ResourceGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;
import org.gradle.work.ChangeType;
import org.gradle.work.FileChange;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;

@CacheableTask
public abstract class CompileThrift extends DefaultTask {

    // Forked from https://github.com/jruyi/thrift-gradle-plugin/blob/aef83035ffe141b0507f5a2254aa1f7193976c4a/src/main/groovy/org/jruyi/gradle/thrift/plugin/CompileThrift.groovy

    private static final Pattern CACHEABLE_JAVA_OPTIONS = Pattern.compile(
            "(?:jakarta_annotations,)?generated_annotations=(?:undated|suppress)(?:,jakarta_annotations)?");

    @Internal
    public abstract ConfigurableFileCollection getSourceItems();

    @Incremental
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public FileCollection getIncrementalSources() {
        return cacheableSourceDirectory() == null ? getSourceItems() : getObjectFactory().fileCollection();
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public FileCollection getCacheableSources() {
        return cacheableSourceDirectory() == null ? getObjectFactory().fileCollection() : getSourceItems();
    }

    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getIncludeDirs();

    @Internal
    public abstract Property<String> getThriftExecutable();

    @Optional
    @Input
    public String getThriftExecutableCommand() {
        return getThriftExecutableFile().isPresent() ? null : getThriftExecutable().getOrElse("thrift");
    }

    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getThriftExecutableFile();

    @Input
    @Optional
    public abstract Property<Boolean> getCreateGenFolder();

    @Input
    @Optional
    public abstract Property<Boolean> getNowarn();

    @Input
    @Optional
    public abstract Property<Boolean> getStrict();

    @Input
    @Optional
    public abstract Property<Boolean> getRecurse();

    @Input
    @Optional
    public abstract Property<Boolean> getDebug();

    @Input
    @Optional
    public abstract Property<Boolean> getVerbose();

    @Input
    public abstract MapProperty<String, String> getGenerators();

    @Inject
    public abstract ExecOperations getExecOperations();

    @Inject
    public abstract ObjectFactory getObjectFactory();

    @Inject
    public abstract FileSystemOperations getFileSystemOperations();

    public CompileThrift() {
        getOutputs().doNotCacheIf("Caching requires a compiler file and deterministic generation",
                                  task -> !((CompileThrift) task).canCacheOutputs());
    }

    private boolean canCacheOutputs() {
        final File directory = cacheableSourceDirectory();
        return directory != null && directory.isDirectory() &&
               getThriftExecutableFile().get().getAsFile().canExecute();
    }

    private File cacheableSourceDirectory() {
        if (!getThriftExecutableFile().isPresent() || getDebug().getOrElse(false) ||
            !getIncludeDirs().isEmpty()) {
            return null;
        }
        final Map<String, String> generators = getGenerators().get();
        final String javaOptions = generators.get("java");
        if (generators.size() != 1 ||
            !("".equals(generators.get("json")) ||
              javaOptions != null && CACHEABLE_JAVA_OPTIONS.matcher(javaOptions).matches())) {
            return null;
        }
        final Set<File> sources = getSourceItems().getFiles();
        if (sources.size() != 1) {
            return null;
        }
        return sources.iterator().next();
    }

    @TaskAction
    void compileThrift(InputChanges inputs) throws IOException {
        final File sourceDirectory = cacheableSourceDirectory();
        if (sourceDirectory != null) {
            if (sourceDirectory.isDirectory()) {
                compileCacheableSources(sourceDirectory);
            } else {
                compileAll(null);
            }
            return;
        }
        if (!inputs.isIncremental()) {
            compileAll(null);
            return;
        }

        final List<File> changedFiles = new ArrayList<>();
        final Iterable<FileChange> fileChanges = inputs.getFileChanges(getSourceItems());
        for (FileChange change : fileChanges) {
            if (change.getChangeType() == ChangeType.REMOVED) {
                compileAll(null);
                return;
            }
            if (change.getFile().getName().endsWith(".thrift")) {
                changedFiles.add(change.getFile());
            }
        }

        final File outputDirFile = getOutputDir().getAsFile().get();
        if (!outputDirFile.exists() && !outputDirFile.mkdirs()) {
            throw new GradleException(
                    "Could not create thrift output directory: " + outputDirFile.getAbsolutePath());
        }

        changedFiles.forEach(changedFile -> {
            compile(changedFile.getAbsolutePath(), null);
        });
    }

    private void compileCacheableSources(File sourceDirectory) throws IOException {
        final Path source = sourceDirectory.getCanonicalFile().toPath();
        final Path output = getOutputDir().get().getAsFile().getCanonicalFile().toPath();
        final Path temporary = getTemporaryDir().getCanonicalFile().toPath();
        if (output.startsWith(source) || source.startsWith(output) ||
            temporary.startsWith(source) || temporary.startsWith(output)) {
            throw new GradleException("Thrift source, output and staging directories must be separate.");
        }

        // Stage the inputs so an include with a checkout-specific path cannot enter the cache.
        Files.createDirectories(temporary);
        final File stagedSources = Files.createTempDirectory(temporary, "thrift-").toFile();
        try {
            getFileSystemOperations().sync(spec -> {
                spec.from(sourceDirectory);
                spec.into(stagedSources);
            });
            compileAll(stagedSources);
        } finally {
            getFileSystemOperations().delete(spec -> spec.delete(stagedSources));
        }
    }

    private void compileAll(File stagedSources) {
        final File outputDirFile = getOutputDir().getAsFile().get();
        // Using same method of File#deleteDir in groovy.
        if (!ResourceGroovyMethods.deleteDir(outputDirFile)) {
            throw new GradleException(
                    "Could not delete thrift output directory: " + outputDirFile.getAbsolutePath());
        }

        if (!outputDirFile.mkdirs()) {
            throw new GradleException(
                    "Could not create thrift output directory: " + outputDirFile.getAbsolutePath());
        }

        // expand all items.
        final Set<String> resolvedSourceItems = stagedSources == null ? new HashSet<>() : new TreeSet<>();
        final Iterable<File> sources = stagedSources == null ? getSourceItems()
                                                             : Collections.singleton(stagedSources);
        sources.forEach(sourceItem -> {
            if (sourceItem.isFile()) {
                resolvedSourceItems.add(sourceItem.getAbsolutePath());
            } else if (sourceItem.isDirectory()) {
                try {
                    getObjectFactory().fileTree().from(sourceItem.getCanonicalPath()).matching(files -> {
                        files.include("**/*.thrift");
                    }).forEach(file -> resolvedSourceItems.add(file.getAbsolutePath()));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            } else if (!sourceItem.exists()) {
                getLogger().warn("Could not find {}. Will ignore it", sourceItem);
            } else {
                getLogger().warn("Unable to handle {}. Will ignore it", sourceItem);
            }
        });

        getLogger().info("Items to be generated for: {}", resolvedSourceItems);

        if (stagedSources != null && getGenerators().get().containsKey("json")) {
            final Set<String> filenames = new HashSet<>();
            for (String source : resolvedSourceItems) {
                if (!filenames.add(new File(source).getName().toLowerCase(Locale.ROOT))) {
                    throw new GradleException("Thrift JSON caching requires unique source filenames: " +
                                              source);
                }
            }
        }
        resolvedSourceItems.forEach(source -> compile(source, stagedSources));
    }

    private void compile(String source, File stagedSources) {
        final File outputDirFile = getOutputDir().getAsFile().get();
        final String executable = getThriftExecutableFile().isPresent() ?
                                  getThriftExecutableFile().get().getAsFile().getAbsolutePath()
                                  : getThriftExecutableCommand();
        final List<String> cmdLine = new ArrayList<>(
                Arrays.asList(executable,
                              getCreateGenFolder().getOrElse(true) ? "-o" : "-out",
                              outputDirFile.getAbsolutePath()));
        getGenerators().get().forEach((key, value) -> {
            cmdLine.add("--gen");

            String cmd = key.trim();
            final String options = value.trim();
            if (!options.isEmpty()) {
                cmd += ':' + options;
            }
            cmdLine.add(cmd);
        });

        getIncludeDirs().forEach(includeDir -> {
            cmdLine.add("-I");
            cmdLine.add(includeDir.getAbsolutePath());
        });

        if (getRecurse().getOrElse(false)) {
            cmdLine.add("-r");
        }
        if (getNowarn().getOrElse(false)) {
            cmdLine.add("-nowarn");
        }
        if (getStrict().getOrElse(false)) {
            cmdLine.add("-strict");
        }
        if (stagedSources != null || getVerbose().getOrElse(false)) {
            cmdLine.add("-v");
        }
        if (getDebug().getOrElse(false)) {
            cmdLine.add("-debug");
        }
        cmdLine.add(source);

        final ByteArrayOutputStream stdout = stagedSources == null ? null : new ByteArrayOutputStream();
        final ExecResult result = getExecOperations().exec(execSpec -> {
            execSpec.commandLine(cmdLine);
            if (stagedSources != null) {
                execSpec.workingDir(stagedSources);
                execSpec.environment("LC_ALL", "C");
                execSpec.environment("TZ", "UTC");
                execSpec.setStandardOutput(stdout);
                execSpec.setIgnoreExitValue(true);
            }
        });

        final int exitCode = result.getExitValue();
        if (exitCode != 0) {
            if (stdout != null) {
                getLogger().error(new String(stdout.toByteArray(), StandardCharsets.UTF_8));
            }
            throw new GradleException("Failed to compile " + source + ", exit=" + exitCode);
        }
        if (stdout != null) {
            final String trace = new String(stdout.toByteArray(), StandardCharsets.UTF_8);
            verifyIncludeTrace(stagedSources.toPath(), Paths.get(source), trace);
            if (getVerbose().getOrElse(false)) {
                getLogger().lifecycle(trace);
            }
        }
    }

    private static void verifyIncludeTrace(Path stagedSources, Path source, String trace) {
        try {
            final Path root = stagedSources.toRealPath();
            final Path input = source.toRealPath();
            final String prefix = "Scanning ";
            final String suffix = " for includes";
            boolean scannedSource = false;
            for (String line : trace.split("\\R")) {
                if (!line.startsWith(prefix) || !line.endsWith(suffix)) {
                    continue;
                }
                final String filename = line.substring(prefix.length(), line.length() - suffix.length());
                final Path scanned = root.resolve(filename).toRealPath();
                if (!scanned.startsWith(root)) {
                    throw new GradleException(
                            "Thrift compilation read outside the declared source directory: " + scanned);
                }
                scannedSource |= scanned.equals(input);
            }
            if (!scannedSource) {
                throw new GradleException("Could not verify Thrift include inputs for " + source);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
