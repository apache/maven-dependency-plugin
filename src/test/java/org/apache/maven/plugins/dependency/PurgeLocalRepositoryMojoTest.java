/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.plugins.dependency;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecution.Source;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.plugins.dependency.utils.ResolverUtil;
import org.apache.maven.project.MavenProject;
import org.apache.maven.shared.utils.logging.MessageUtils;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.artifact.DefaultArtifactType;
import org.eclipse.aether.graph.DefaultDependencyNode;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyFilter;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.LocalRepositoryManager;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.util.artifact.DefaultArtifactTypeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import static org.apache.maven.api.plugin.testing.MojoExtension.setVariableValueToObject;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("deprecation")
class PurgeLocalRepositoryMojoTest {

    private static final String GROUP_PATH = "org/example";

    @TempDir
    Path localRepo;

    private MavenProject project;

    private MavenSession session;

    private ResolverUtil resolverUtil;

    private RepositorySystemSession repositorySession;

    private PurgeLocalRepositoryMojo mojo;

    @BeforeEach
    void setUp() throws Exception {
        project = mock(MavenProject.class);
        session = mock(MavenSession.class);
        resolverUtil = mock(ResolverUtil.class);

        DefaultArtifactTypeRegistry typeRegistry = new DefaultArtifactTypeRegistry();
        typeRegistry.add(new DefaultArtifactType("jar", "jar", "", "java"));
        typeRegistry.add(new DefaultArtifactType("custom", "cext", "", "java"));
        repositorySession = mock(RepositorySystemSession.class);
        when(repositorySession.getArtifactTypeRegistry()).thenReturn(typeRegistry);
        when(repositorySession.getLocalRepository()).thenReturn(new LocalRepository(localRepo.toFile()));
        when(session.getRepositorySession()).thenReturn(repositorySession);

        org.apache.maven.artifact.Artifact projectArtifact = new org.apache.maven.artifact.DefaultArtifact(
                "org.example.project", "project", "1.0", null, "jar", null, new DefaultArtifactHandler("jar"));
        when(project.getArtifact()).thenReturn(projectArtifact);
        when(project.getId()).thenReturn("org.example.project:project:jar:1.0");
        when(project.getArtifactId()).thenReturn("project");
        when(project.getRemoteProjectRepositories()).thenReturn(Collections.<RemoteRepository>emptyList());

        MojoExecution mojoExecution = mock(MojoExecution.class);
        when(mojoExecution.getSource()).thenReturn(Source.CLI);

        mojo = new PurgeLocalRepositoryMojo(project, session, resolverUtil);
        setVariableValueToObject(mojo, "reactorProjects", Collections.singletonList(project));
        setVariableValueToObject(mojo, "mojoExecution", mojoExecution);
        setVariableValueToObject(mojo, "reResolve", false);
        setVariableValueToObject(mojo, "actTransitively", true);
        setVariableValueToObject(mojo, "resolutionFuzziness", "version");
    }

    private void resolvesTo(Artifact... artifacts) throws Exception {
        when(resolverUtil.resolveDependenciesForArtifact(
                        any(Artifact.class), anyList(), any(), anyList(), any(DependencyFilter.class)))
                .thenReturn(Arrays.asList(artifacts));
    }

    private Path file(String relativePath) throws IOException {
        Path file = localRepo.resolve(relativePath);
        Files.createDirectories(file.getParent());
        return Files.write(file, new byte[0]);
    }

    private Path artifactFile(String artifactId, String version) throws IOException {
        return file(GROUP_PATH + "/" + artifactId + "/" + version + "/" + artifactId + "-" + version + ".jar");
    }

    private static Artifact artifact(String artifactId, String version) {
        return new DefaultArtifact("org.example", artifactId, "jar", version);
    }

    /**
     * Lays installed artifacts out under {@code installed/tag-1/} and cached ones under {@code cached/<repository>/},
     * like a split enhanced local repository.
     */
    private void splitLocalRepository() {
        LocalRepositoryManager localRepositoryManager = mock(LocalRepositoryManager.class);
        when(localRepositoryManager.getRepository()).thenReturn(new LocalRepository(localRepo.toFile()));
        when(localRepositoryManager.getPathForLocalArtifact(any(Artifact.class)))
                .thenAnswer(invocation -> "installed/tag-1/" + layoutPath(invocation.getArgument(0)));
        when(localRepositoryManager.getPathForRemoteArtifact(any(Artifact.class), any(RemoteRepository.class), any()))
                .thenAnswer(invocation ->
                        "cached/" + invocation.<RemoteRepository>getArgument(1).getId() + "/"
                                + layoutPath(invocation.getArgument(0)));
        when(repositorySession.getLocalRepositoryManager()).thenReturn(localRepositoryManager);
        when(project.getRemoteProjectRepositories())
                .thenReturn(Collections.singletonList(
                        new RemoteRepository.Builder("central", "default", "https://repo.example").build()));
    }

    private static String layoutPath(Artifact artifact) {
        return artifact.getGroupId().replace('.', '/') + "/" + artifact.getArtifactId() + "/"
                + artifact.getBaseVersion() + "/" + artifact.getArtifactId() + "-" + artifact.getVersion() + "."
                + artifact.getExtension();
    }

    @Test
    void splitLocalRepositoryDeletesInstalledAndCachedCopies() throws Exception {
        Path plain = artifactFile("lib", "1.0");
        Path installed = file("installed/tag-1/" + GROUP_PATH + "/lib/1.0/lib-1.0.jar");
        Path cached = file("cached/central/" + GROUP_PATH + "/lib/1.0/lib-1.0.jar");
        Path otherVersion = file("installed/tag-1/" + GROUP_PATH + "/lib/2.0/lib-2.0.jar");
        splitLocalRepository();
        resolvesTo(artifact("lib", "1.0"));

        mojo.execute();

        assertThat(plain.getParent()).doesNotExist();
        assertThat(installed.getParent()).doesNotExist();
        assertThat(cached.getParent()).doesNotExist();
        assertThat(otherVersion).exists();
    }

    @Test
    void manualIncludeDeletesAnArtifactWithoutPomFromThePlainLocalRepository() throws Exception {
        Path jar = artifactFile("lib", "1.0");
        Path sibling = artifactFile("sibling", "1.0");
        Log log = mock(Log.class);
        mojo.setLog(log);
        setVariableValueToObject(mojo, "manualInclude", "org.example:lib");

        mojo.execute();

        assertThat(jar.getParent().getParent()).doesNotExist();
        assertThat(sibling).exists();
        ArgumentCaptor<CharSequence> info = ArgumentCaptor.forClass(CharSequence.class);
        verify(log, atLeastOnce()).info(info.capture());
        assertThat(info.getAllValues())
                .anyMatch(message -> MessageUtils.stripAnsiCodes(message.toString())
                        .startsWith("Deleting 1 manual dependency from "));
    }

    @Test
    void splitLocalRepositoryManualIncludeDeletesInstalledCopy() throws Exception {
        Path installed = file("installed/tag-1/" + GROUP_PATH + "/lib/1.0-SNAPSHOT/lib-1.0-SNAPSHOT.pom");
        Path sibling = file("installed/tag-1/" + GROUP_PATH + "/sibling/1.0/sibling-1.0.pom");
        splitLocalRepository();
        setVariableValueToObject(mojo, "manualInclude", "org.example:lib");

        mojo.execute();

        assertThat(installed.getParent().getParent()).doesNotExist();
        assertThat(sibling).exists();
    }

    @Test
    void fileFuzzinessDeletesOnlyTheFileWithTheClassifier() throws Exception {
        Path main = artifactFile("lib", "1.0");
        Path sources = file(GROUP_PATH + "/lib/1.0/lib-1.0-sources.jar");
        setVariableValueToObject(mojo, "resolutionFuzziness", "file");
        resolvesTo(new DefaultArtifact("org.example", "lib", "sources", "jar", "1.0"));

        mojo.execute();

        assertThat(sources).doesNotExist();
        assertThat(main).exists();
    }

    @Test
    void fileFuzzinessDeletesTheTimestampedSnapshotFile() throws Exception {
        String directory = GROUP_PATH + "/lib/1.0-SNAPSHOT/";
        Path timestamped = file(directory + "lib-1.0-20261226.120000-1.jar");
        Path snapshot = file(directory + "lib-1.0-SNAPSHOT.jar");
        setVariableValueToObject(mojo, "resolutionFuzziness", "file");
        resolvesTo(artifact("lib", "1.0-20261226.120000-1"));

        mojo.execute();

        assertThat(timestamped).doesNotExist();
        assertThat(snapshot).exists();
    }

    @Test
    void artifactIdFuzzinessWithSnapshotsOnlyDeletesOnlySnapshotVersions() throws Exception {
        Path snapshot = artifactFile("lib", "1.0-SNAPSHOT");
        Path otherSnapshot = artifactFile("lib", "2.0-SNAPSHOT");
        Path release = artifactFile("lib", "1.0");
        Path sibling = artifactFile("sibling", "1.0-SNAPSHOT");
        setVariableValueToObject(mojo, "resolutionFuzziness", "artifactId");
        setVariableValueToObject(mojo, "snapshotsOnly", true);
        resolvesTo(artifact("lib", "1.0-SNAPSHOT"));

        mojo.execute();

        assertThat(snapshot.getParent()).doesNotExist();
        assertThat(otherSnapshot.getParent()).doesNotExist();
        assertThat(release).exists();
        assertThat(sibling).exists();
    }

    @Test
    void groupIdFuzzinessWithSnapshotsOnlyDeletesOnlySnapshotVersions() throws Exception {
        Path snapshot = artifactFile("lib", "1.0-SNAPSHOT");
        Path release = artifactFile("lib", "1.0");
        Path siblingSnapshot = artifactFile("sibling", "3.0-SNAPSHOT");
        Path siblingRelease = artifactFile("sibling", "3.0");
        Path subGroupSnapshot = file(GROUP_PATH + "/sub/deep/1.0-SNAPSHOT/deep-1.0-SNAPSHOT.jar");
        Path subGroupRelease = file(GROUP_PATH + "/sub/deep/1.0/deep-1.0.jar");
        Path otherGroup = file("org/other/lib/1.0-SNAPSHOT/lib-1.0-SNAPSHOT.jar");
        setVariableValueToObject(mojo, "resolutionFuzziness", "groupId");
        setVariableValueToObject(mojo, "snapshotsOnly", true);
        resolvesTo(artifact("lib", "1.0-SNAPSHOT"));

        mojo.execute();

        assertThat(snapshot.getParent()).doesNotExist();
        assertThat(siblingSnapshot.getParent()).doesNotExist();
        assertThat(subGroupSnapshot.getParent()).doesNotExist();
        assertThat(release).exists();
        assertThat(siblingRelease).exists();
        assertThat(subGroupRelease).exists();
        assertThat(otherGroup).exists();
    }

    @Test
    void artifactIdFuzzinessWithoutSnapshotsOnlyDeletesWholeArtifactDirectory() throws Exception {
        Path snapshot = artifactFile("lib", "1.0-SNAPSHOT");
        Path release = artifactFile("lib", "1.0");
        Path sibling = artifactFile("sibling", "1.0");
        setVariableValueToObject(mojo, "resolutionFuzziness", "artifactId");
        resolvesTo(artifact("lib", "1.0-SNAPSHOT"));

        mojo.execute();

        assertThat(snapshot).doesNotExist();
        assertThat(release).doesNotExist();
        assertThat(localRepo.resolve(GROUP_PATH + "/lib")).doesNotExist();
        assertThat(sibling).exists();
    }

    @Test
    void groupIdFuzzinessWithoutSnapshotsOnlyDeletesWholeGroupDirectory() throws Exception {
        Path lib = artifactFile("lib", "1.0");
        Path sibling = artifactFile("sibling", "1.0");
        Path otherGroup = file("org/other/lib/1.0/lib-1.0.jar");
        setVariableValueToObject(mojo, "resolutionFuzziness", "groupId");
        resolvesTo(artifact("lib", "1.0"));

        mojo.execute();

        assertThat(lib).doesNotExist();
        assertThat(sibling).doesNotExist();
        assertThat(localRepo.resolve(GROUP_PATH)).doesNotExist();
        assertThat(otherGroup).exists();
    }

    @Test
    void includeMatchesCustomArtifactType() throws Exception {
        DependencyFilter filter = purgeFilterFor("include", "org.example:custom-lib:custom:1.0");

        assertThat(filter.accept(node("custom-lib", "1.0", "custom"), Collections.emptyList()))
                .as("type")
                .isTrue();
        assertThat(filter.accept(node("other-lib", "1.0", "custom"), Collections.emptyList()))
                .as("other artifactId")
                .isFalse();
        assertThat(filter.accept(node("custom-lib", "1.0", "jar"), Collections.emptyList()))
                .as("other type")
                .isFalse();
    }

    @Test
    void includeStillMatchesFileExtension() throws Exception {
        DependencyFilter filter = purgeFilterFor("include", "org.example:custom-lib:cext:1.0");

        assertThat(filter.accept(node("custom-lib", "1.0", "custom"), Collections.emptyList()))
                .isTrue();
    }

    @Test
    void includeSupportsWildcardsAroundCustomArtifactType() throws Exception {
        DependencyFilter filter = purgeFilterFor("include", "org.example:custom-*:custom");

        assertThat(filter.accept(node("custom-lib", "1.0", "custom"), Collections.emptyList()))
                .isTrue();
        assertThat(filter.accept(node("other-lib", "1.0", "custom"), Collections.emptyList()))
                .isFalse();
    }

    @Test
    void nodeWithoutTypePropertyFallsBackToTheExtension() throws Exception {
        DependencyFilter filter = purgeFilterFor("include", "org.example:lib:jar");
        // a plain artifact has no "type" property
        DefaultDependencyNode untyped =
                new DefaultDependencyNode(new Dependency(new DefaultArtifact("org.example:lib:jar:1.0"), "compile"));

        assertThat(filter.accept(untyped, Collections.emptyList())).isTrue();
    }

    @Test
    void excludeMatchesCustomArtifactType() throws Exception {
        DependencyFilter filter = purgeFilterFor("exclude", "org.example:custom-lib:custom");

        assertThat(filter.accept(node("custom-lib", "1.0", "custom"), Collections.emptyList()))
                .isFalse();
        assertThat(filter.accept(node("custom-lib", "1.0", "jar"), Collections.emptyList()))
                .isTrue();
        assertThat(filter.accept(node("other-lib", "1.0", "custom"), Collections.emptyList()))
                .isTrue();
    }

    private DependencyFilter purgeFilterFor(String parameter, String pattern) throws Exception {
        setVariableValueToObject(mojo, parameter, pattern);
        resolvesTo();

        mojo.execute();

        ArgumentCaptor<DependencyFilter> filter = ArgumentCaptor.forClass(DependencyFilter.class);
        verify(resolverUtil)
                .resolveDependenciesForArtifact(any(Artifact.class), anyList(), any(), anyList(), filter.capture());
        return filter.getValue();
    }

    private static DefaultDependencyNode node(String artifactId, String version, String type) {
        String extension = "custom".equals(type) ? "cext" : type;
        Artifact artifact = new DefaultArtifact(
                "org.example",
                artifactId,
                "",
                extension,
                version,
                new DefaultArtifactType(type, extension, "", "java"));
        return new DefaultDependencyNode(new Dependency(artifact, "compile"));
    }
}
