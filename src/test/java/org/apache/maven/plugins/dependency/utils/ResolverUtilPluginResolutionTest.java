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
package org.apache.maven.plugins.dependency.utils;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Exclusion;
import org.apache.maven.model.Plugin;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.DefaultSessionData;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifactType;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactDescriptorRequest;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.aether.util.artifact.DefaultArtifactTypeRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Plugin resolutions are shared by the modules of a build. */
@ExtendWith(MockitoExtension.class)
class ResolverUtilPluginResolutionTest {

    @TempDir
    private Path localRepository;

    @Mock
    private RepositorySystem repositorySystem;

    @Mock
    private MavenSession mavenSession;

    @Mock
    private MavenProject module;

    private final DefaultRepositorySystemSession repositorySession = new DefaultRepositorySystemSession();

    private ResolverUtil resolverUtil;

    @BeforeEach
    void setUp() throws Exception {
        repositorySession.setArtifactTypeRegistry(
                new DefaultArtifactTypeRegistry().add(new DefaultArtifactType("maven-plugin", "jar", "", "java")));
        lenient().when(mavenSession.getRepositorySession()).thenReturn(repositorySession);
        lenient().when(mavenSession.getCurrentProject()).thenReturn(module);
        repositories("central", "central");
        lenient().when(repositorySystem.readArtifactDescriptor(any(), any())).thenAnswer(invocation -> {
            ArtifactDescriptorRequest request = invocation.getArgument(1);
            return new ArtifactDescriptorResult(request).setArtifact(request.getArtifact());
        });
        lenient().when(repositorySystem.resolveArtifact(any(), any())).thenAnswer(invocation -> {
            ArtifactRequest request = invocation.getArgument(1);
            return new ArtifactResult(request).setArtifact(downloaded(request.getArtifact()));
        });
        lenient().when(repositorySystem.resolveDependencies(any(), any())).thenAnswer(invocation -> {
            DependencyRequest request = invocation.getArgument(1);
            return resolved(request.getCollectRequest());
        });
        resolverUtil = new ResolverUtil(repositorySystem, () -> mavenSession);
    }

    @Test
    void equalRequestsAreResolvedOncePerBuild() throws Exception {
        Artifact first = resolverUtil.resolvePlugin(plugin());
        List<Artifact> firstDependencies = resolverUtil.resolveDependencies(plugin(), d -> true);
        firstDependencies.clear();

        assertThat(resolverUtil.resolvePlugin(plugin())).isEqualTo(first);
        assertThat(resolverUtil.resolveDependencies(plugin(), d -> true)).hasSize(1);

        verify(repositorySystem).readArtifactDescriptor(any(), any());
        verify(repositorySystem).resolveArtifact(any(), any());
        verify(repositorySystem).resolveDependencies(any(), any());
    }

    @Test
    void anotherBuildResolvesAgain() throws Exception {
        resolverUtil.resolvePlugin(plugin());
        when(mavenSession.getRepositorySession())
                .thenReturn(new DefaultRepositorySystemSession(repositorySession).setData(new DefaultSessionData()));

        resolverUtil.resolvePlugin(plugin());

        verify(repositorySystem, times(2)).resolveArtifact(any(), any());
    }

    @Test
    void eachRepositoryListIsItsOwnRequest() throws Exception {
        resolverUtil.resolvePlugin(plugin());
        resolverUtil.resolveDependencies(plugin(), d -> true);

        repositories("other", "central");
        resolverUtil.resolvePlugin(plugin());
        resolverUtil.resolveDependencies(plugin(), d -> true);

        verify(repositorySystem, times(2)).resolveArtifact(any(), any());
        verify(repositorySystem, times(2)).resolveDependencies(any(), any());

        repositories("other", "other");
        resolverUtil.resolvePlugin(plugin());
        resolverUtil.resolveDependencies(plugin(), d -> true);

        verify(repositorySystem, times(2)).resolveArtifact(any(), any());
        verify(repositorySystem, times(2)).resolveDependencies(any(), any());
    }

    @Test
    void pluginDependenciesAreCollectedFromPluginRepositories() throws Exception {
        repositories("plugins", "central");
        ArgumentCaptor<DependencyRequest> request = ArgumentCaptor.forClass(DependencyRequest.class);

        resolverUtil.resolveDependencies(plugin(dependency("1")), d -> true);

        verify(repositorySystem).resolveDependencies(any(), request.capture());
        assertThat(request.getValue().getCollectRequest().getRepositories())
                .extracting(RemoteRepository::getId)
                .containsExactly("plugins");
    }

    @Test
    void pluginDependenciesAndTheirExclusionsArePartOfTheRequest() throws Exception {
        resolverUtil.resolveDependencies(plugin(), d -> true);
        resolverUtil.resolveDependencies(plugin(dependency("1")), d -> true);
        resolverUtil.resolveDependencies(plugin(dependency("2")), d -> true);
        Dependency excluding = dependency("1");
        Exclusion exclusion = new Exclusion();
        exclusion.setGroupId("g");
        exclusion.setArtifactId("excluded");
        excluding.addExclusion(exclusion);
        resolverUtil.resolveDependencies(plugin(excluding), d -> true);

        verify(repositorySystem, times(4)).resolveDependencies(any(), any());

        // equal to the first request once the filter has removed the dependency
        resolverUtil.resolveDependencies(plugin(dependency("1")), d -> false);

        verify(repositorySystem, times(4)).resolveDependencies(any(), any());
    }

    @Test
    void failuresAreNotKept() throws Exception {
        doThrow(new ArtifactResolutionException(Collections.emptyList(), "missing"))
                .doAnswer(invocation -> {
                    ArtifactRequest request = invocation.getArgument(1);
                    return new ArtifactResult(request).setArtifact(downloaded(request.getArtifact()));
                })
                .when(repositorySystem)
                .resolveArtifact(any(), any());

        assertThatThrownBy(() -> resolverUtil.resolvePlugin(plugin()))
                .isInstanceOf(ArtifactResolutionException.class)
                .hasMessage("missing");
        assertThat(resolverUtil.resolvePlugin(plugin()).getArtifactId()).isEqualTo("plugin");
    }

    @Test
    void purgedArtifactsAreResolvedAgain() throws Exception {
        File file = resolverUtil.resolvePlugin(plugin()).getFile();
        resolverUtil.resolveDependencies(plugin(), d -> true);
        Files.delete(file.toPath());

        resolverUtil.resolveDependencies(plugin(), d -> true);
        Files.delete(file.toPath());
        resolverUtil.resolvePlugin(plugin());

        assertThat(file).exists();
        verify(repositorySystem, times(2)).resolveDependencies(any(), any());
        verify(repositorySystem, times(2)).resolveArtifact(any(), any());
    }

    @Test
    void reactorArtifactsAreResolvedEveryTime() throws Exception {
        MavenProject reactorPlugin = new MavenProject();
        reactorPlugin.setGroupId("g");
        reactorPlugin.setArtifactId("plugin");
        reactorPlugin.setVersion("1.0-SNAPSHOT");
        lenient().when(mavenSession.getAllProjects()).thenReturn(Collections.singletonList(reactorPlugin));
        Plugin plugin = plugin();
        plugin.setVersion("1.0-SNAPSHOT");

        resolverUtil.resolvePlugin(plugin);
        resolverUtil.resolvePlugin(plugin);

        verify(repositorySystem, times(2)).resolveArtifact(any(), any());
    }

    @Test
    void parallelModulesResolveARequestOnce() throws Exception {
        CountDownLatch resolving = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
                    resolving.countDown();
                    release.await(1, TimeUnit.MINUTES);
                    DependencyRequest request = invocation.getArgument(1);
                    return resolved(request.getCollectRequest());
                })
                .when(repositorySystem)
                .resolveDependencies(any(), any());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<List<Artifact>> first = executor.submit(() -> resolverUtil.resolveDependencies(plugin(), d -> true));
            assertThat(resolving.await(1, TimeUnit.MINUTES)).isTrue();
            AtomicReference<Thread> second = new AtomicReference<>();
            Future<List<Artifact>> other = executor.submit(() -> {
                second.set(Thread.currentThread());
                return resolverUtil.resolveDependencies(plugin(), d -> true);
            });
            // let the second module get as far as it can before the first one finishes
            while (second.get() == null
                    || (second.get().getState() != Thread.State.BLOCKED
                            && second.get().getState() != Thread.State.TIMED_WAITING)) {
                Thread.sleep(5);
            }
            release.countDown();

            assertThat(other.get(1, TimeUnit.MINUTES)).isEqualTo(first.get(1, TimeUnit.MINUTES));
            verify(repositorySystem).resolveDependencies(any(), any());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    private Artifact downloaded(Artifact artifact) {
        Path file = localRepository.resolve(artifact.getArtifactId() + "-" + artifact.getVersion() + ".jar");
        try {
            Files.write(file, new byte[0]);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return artifact.setFile(file.toFile());
    }

    private DependencyResult resolved(CollectRequest request) {
        DependencyRequest dependencyRequest = new DependencyRequest(request, null);
        ArtifactResult result = new ArtifactResult(new ArtifactRequest())
                .setArtifact(downloaded(request.getRoot().getArtifact()));
        return new DependencyResult(dependencyRequest)
                .setArtifactResults(new ArrayList<>(Collections.singletonList(result)));
    }

    private void repositories(String pluginRepository, String projectRepository) {
        lenient().when(module.getRemotePluginRepositories()).thenReturn(Arrays.asList(repository(pluginRepository)));
        lenient().when(module.getRemoteProjectRepositories()).thenReturn(Arrays.asList(repository(projectRepository)));
    }

    private static RemoteRepository repository(String id) {
        return new RemoteRepository.Builder(id, "default", "https://" + id + ".invalid/maven2").build();
    }

    private static Plugin plugin(Dependency... dependencies) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("g");
        plugin.setArtifactId("plugin");
        plugin.setVersion("1.0");
        plugin.setDependencies(new ArrayList<>(Arrays.asList(dependencies)));
        return plugin;
    }

    private static Dependency dependency(String version) {
        Dependency dependency = new Dependency();
        dependency.setGroupId("g");
        dependency.setArtifactId("dep");
        dependency.setVersion(version);
        return dependency;
    }
}
