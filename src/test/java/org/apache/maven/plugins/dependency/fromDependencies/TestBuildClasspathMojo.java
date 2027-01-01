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
package org.apache.maven.plugins.dependency.fromDependencies;

import javax.inject.Inject;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.maven.api.plugin.testing.InjectMojo;
import org.apache.maven.api.plugin.testing.MojoParameter;
import org.apache.maven.api.plugin.testing.MojoTest;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugins.dependency.utils.DependencyUtil;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.repository.LocalRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.AssertionsKt.assertNotNull;
import static org.junit.jupiter.api.AssertionsKt.assertNull;
import static org.mockito.Mockito.when;

@MojoTest
class TestBuildClasspathMojo {

    @TempDir
    private File testDir;

    @Inject
    private MavenSession session;

    @Inject
    private MavenProject project;

    /**
     * Tests the proper discovery and configuration of the mojo.
     */
    @Test
    @InjectMojo(goal = "build-classpath")
    void testEnvironment(BuildClasspathMojo mojo) throws Exception {

        Set<Artifact> artifacts = getArtifacts();
        when(project.getArtifacts()).thenReturn(artifacts);

        mojo.execute();
        try {
            mojo.readClasspathFile();

            fail("Expected an illegal Argument Exception");
        } catch (IllegalArgumentException e) {
            // expected to catch this.
        }

        mojo.setOutputFile(new File(testDir, "buildClasspath.txt"));
        mojo.execute();

        String file = mojo.readClasspathFile();
        assertNotNull(file);
        assertFalse(file.isEmpty());

        assertTrue(file.contains(File.pathSeparator));
        assertTrue(file.contains(File.separator));

        String fileSep = "#####";
        String pathSep = "%%%%%";

        mojo.setFileSeparator(fileSep);
        mojo.setPathSeparator(pathSep);
        mojo.execute();

        file = mojo.readClasspathFile();
        assertNotNull(file);
        assertFalse(file.isEmpty());

        assertFalse(file.contains(File.pathSeparator));
        assertFalse(file.contains(File.separator));
        assertTrue(file.contains(fileSep));
        assertTrue(file.contains(pathSep));

        String propertyValue = project.getProperties().getProperty("outputProperty");
        assertNull(propertyValue);
        mojo.setOutputProperty("outputProperty");
        mojo.execute();
        propertyValue = project.getProperties().getProperty("outputProperty");
        assertNotNull(propertyValue);
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testPath(BuildClasspathMojo mojo) {

        File localRepo = new File(testDir, "local-rep").getAbsoluteFile();

        RepositorySystemSession repoSession = Mockito.mock(RepositorySystemSession.class);
        when(repoSession.getLocalRepository()).thenReturn(new LocalRepository(localRepo));
        when(session.getRepositorySession()).thenReturn(repoSession);

        Artifact artifact = new DefaultArtifact(
                "testGroupId", "release", "1.0", null, "jar", "", new DefaultArtifactHandler("jar"));
        artifact.setFile(new File(localRepo, "release-1.0.jar"));

        StringBuilder sb = new StringBuilder();
        mojo.setPrefix(null);
        mojo.setStripVersion(false);
        mojo.appendArtifactPath(artifact, sb);
        assertEquals(artifact.getFile().getPath(), sb.toString());

        mojo.setLocalRepoProperty("$M2_REPO");
        sb = new StringBuilder();
        mojo.appendArtifactPath(artifact, sb);
        assertEquals("$M2_REPO" + File.separator + artifact.getFile().getName(), sb.toString());

        mojo.setLocalRepoProperty("%M2_REPO%");
        sb = new StringBuilder();
        mojo.appendArtifactPath(artifact, sb);
        assertEquals("%M2_REPO%" + File.separator + artifact.getFile().getName(), sb.toString());

        mojo.setLocalRepoProperty("%M2_REPO%");
        sb = new StringBuilder();
        mojo.setPrependGroupId(true);
        mojo.appendArtifactPath(artifact, sb);
        assertEquals(
                "%M2_REPO%" + File.separator + DependencyUtil.getFormattedFileName(artifact, false, false),
                sb.toString(),
                "If prefix is null, prependGroupId has no impact ");

        mojo.setLocalRepoProperty("");
        mojo.setPrefix("prefix");
        sb = new StringBuilder();
        mojo.setPrependGroupId(true);
        mojo.appendArtifactPath(artifact, sb);
        assertEquals(
                "prefix" + File.separator + DependencyUtil.getFormattedFileName(artifact, false, true), sb.toString());
        mojo.setPrependGroupId(false);

        mojo.setLocalRepoProperty("");
        mojo.setPrefix("prefix");
        sb = new StringBuilder();
        mojo.appendArtifactPath(artifact, sb);
        assertEquals("prefix" + File.separator + artifact.getFile().getName(), sb.toString());

        mojo.setPrefix("prefix");
        mojo.setStripVersion(true);
        sb = new StringBuilder();
        mojo.appendArtifactPath(artifact, sb);
        assertEquals("prefix" + File.separator + DependencyUtil.getFormattedFileName(artifact, true), sb.toString());
    }

    private static String sep(String path) {
        return path.replace("/", File.separator);
    }

    private String layoutPath(BuildClasspathMojo mojo, Artifact artifact) {
        StringBuilder sb = new StringBuilder();
        mojo.appendArtifactPath(artifact, sb);
        return sb.toString();
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testRepositoryLayoutWithClassifier(BuildClasspathMojo mojo) {
        Artifact artifact = new DefaultArtifact(
                "org.test", "lib", "1.0", null, "jar", "sources", new DefaultArtifactHandler("jar"));
        artifact.setFile(new File(testDir, "module/target/classes"));

        mojo.setPrefix("repository");
        mojo.setUseRepositoryLayout(true);
        assertEquals(sep("repository/org/test/lib/1.0/lib-1.0-sources.jar"), layoutPath(mojo, artifact));

        // negative control: without the layout only the file name is used
        mojo.setUseRepositoryLayout(false);
        assertEquals(sep("repository/lib-1.0-sources.jar"), layoutPath(mojo, artifact));
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testRepositoryLayoutUsesBaseVersionOfTimestampedSnapshot(BuildClasspathMojo mojo) {
        Artifact artifact = new DefaultArtifact(
                "org.test", "lib", "1.0-20260101.120000-1", null, "jar", "", new DefaultArtifactHandler("jar"));
        artifact.setBaseVersion("1.0-SNAPSHOT");
        artifact.setFile(new File(testDir, "lib.jar"));

        mojo.setPrefix("repository");
        mojo.setUseBaseVersion(false);
        mojo.setUseRepositoryLayout(true);
        assertEquals(sep("repository/org/test/lib/1.0-SNAPSHOT/lib-1.0-SNAPSHOT.jar"), layoutPath(mojo, artifact));

        // negative control: without the layout useBaseVersion=false keeps the timestamp
        mojo.setUseRepositoryLayout(false);
        assertEquals(sep("repository/lib-1.0-20260101.120000-1.jar"), layoutPath(mojo, artifact));
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testRepositoryLayoutIgnoresStripAndPrepend(BuildClasspathMojo mojo) {
        Artifact artifact =
                new DefaultArtifact("org.test", "lib", "1.0", null, "jar", "tests", new DefaultArtifactHandler("jar"));
        artifact.setFile(new File(testDir, "lib.jar"));

        mojo.setPrefix("repository");
        mojo.setStripVersion(true);
        mojo.setPrependGroupId(true);
        mojo.setStripClassifier(true);
        mojo.setUseRepositoryLayout(true);
        assertEquals(sep("repository/org/test/lib/1.0/lib-1.0-tests.jar"), layoutPath(mojo, artifact));

        // negative control: without the layout the same flags change the name
        mojo.setUseRepositoryLayout(false);
        assertEquals(sep("repository/org.test.lib.jar"), layoutPath(mojo, artifact));
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testClasspathFileAndPropertyHoldTheSameString(BuildClasspathMojo mojo) throws Exception {
        when(project.getArtifacts())
                .thenReturn(orderedArtifacts(
                        artifact("org.test", "get-artifact", "1.0", ""),
                        artifact("org.test", "get-artifact-transitive", "1.0", "")));

        File out = new File(testDir, "target/classpath.txt");
        mojo.setOutputFile(out);
        mojo.setOutputProperty("classpath.property");
        mojo.setPrefix("PREFIX");
        mojo.setFileSeparator("/");
        mojo.setPathSeparator(":");
        mojo.execute();

        String expected = "PREFIX/get-artifact-1.0.jar:PREFIX/get-artifact-transitive-1.0.jar";
        assertEquals(expected, mojo.readClasspathFile());
        assertEquals(expected, project.getProperties().getProperty("classpath.property"));
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testClasspathKeepsClassifierAndOrder(BuildClasspathMojo mojo) throws Exception {
        when(project.getArtifacts())
                .thenReturn(orderedArtifacts(
                        artifact("org.apache.maven", "maven-profile", "2.0.6", ""),
                        artifact("junit", "junit", "3.8.1", ""),
                        artifact("org.apache.maven", "maven-project", "2.0.6", "sources")));

        mojo.setOutputFile(new File(testDir, "classpath.txt"));
        mojo.setPrefix("PREFIX");
        mojo.setFileSeparator("/");
        mojo.setPathSeparator(":");
        mojo.execute();

        assertEquals(
                "PREFIX/maven-profile-2.0.6.jar:PREFIX/junit-3.8.1.jar:PREFIX/maven-project-2.0.6-sources.jar",
                mojo.readClasspathFile());
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    void testClasspathWithPrependGroupIdAndStripClassifier(BuildClasspathMojo mojo) throws Exception {
        when(project.getArtifacts())
                .thenReturn(orderedArtifacts(
                        artifact("org.apache.maven", "maven-profile", "2.0.6", ""),
                        artifact("org.codehaus.plexus", "plexus-utils", "1.4.1", ""),
                        artifact("org.apache.maven", "maven-project", "2.0.6", "sources")));

        mojo.setOutputFile(new File(testDir, "classpath.txt"));
        mojo.setPrefix("PREFIX");
        mojo.setFileSeparator("/");
        mojo.setPathSeparator(":");
        mojo.setPrependGroupId(true);
        mojo.setStripClassifier(true);
        mojo.execute();

        assertEquals(
                "PREFIX/org.apache.maven.maven-profile-2.0.6.jar"
                        + ":PREFIX/org.codehaus.plexus.plexus-utils-1.4.1.jar"
                        + ":PREFIX/org.apache.maven.maven-project-2.0.6.jar",
                mojo.readClasspathFile());
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    @MojoParameter(name = "excludeOptional", value = "true")
    void testExcludeOptional(BuildClasspathMojo mojo) throws Exception {
        Artifact optional = artifact("org.test", "optional", "1.0", "");
        optional.setOptional(true);
        when(project.getArtifacts())
                .thenReturn(orderedArtifacts(artifact("org.test", "required", "1.0", ""), optional));

        assertEquals("PREFIX/required-1.0.jar", classpath(mojo));
    }

    @Test
    @InjectMojo(goal = "build-classpath")
    @MojoParameter(name = "excludeReactor", value = "true")
    void testExcludeReactor(BuildClasspathMojo mojo) throws Exception {
        MavenProject module = new MavenProject();
        module.setGroupId("org.test");
        module.setArtifactId("module");
        module.setVersion("1.0");
        module.setArtifact(artifact("org.test", "module", "1.0", ""));
        when(session.getProjects()).thenReturn(Collections.singletonList(module));
        when(project.getArtifacts())
                .thenReturn(orderedArtifacts(
                        artifact("org.test", "module", "1.0", ""), artifact("org.test", "external", "1.0", "")));

        assertEquals("PREFIX/external-1.0.jar", classpath(mojo));
    }

    private String classpath(BuildClasspathMojo mojo) throws Exception {
        mojo.setPrefix("PREFIX");
        mojo.setFileSeparator("/");
        mojo.setOutputProperty("classpath.property");
        mojo.execute();
        return project.getProperties().getProperty("classpath.property");
    }

    private static Artifact artifact(String groupId, String artifactId, String version, String classifier) {
        Artifact artifact = new DefaultArtifact(
                groupId, artifactId, version, null, "jar", classifier, new DefaultArtifactHandler("jar"));
        artifact.setFile(new File("repo", artifactId + "-" + version + ".jar"));
        return artifact;
    }

    private static Set<Artifact> orderedArtifacts(Artifact... artifacts) {
        return new LinkedHashSet<>(Arrays.asList(artifacts));
    }

    private Set<Artifact> getArtifacts() {
        Artifact artifact1 = new DefaultArtifact(
                "testGroupId", "release1", "1.0", null, "jar", "", new DefaultArtifactHandler("jar"));
        artifact1.setFile(new File(testDir, "local-repo/release1-1.0.jar"));
        Artifact artifact2 = new DefaultArtifact(
                "testGroupId", "release2", "1.0", null, "jar", "", new DefaultArtifactHandler("jar"));
        artifact2.setFile(new File(testDir, "local-repo/release2-1.0.jar"));
        Set<Artifact> artifacts = new HashSet<>();
        artifacts.add(artifact1);
        artifacts.add(artifact2);
        return artifacts;
    }
}
