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

import javax.inject.Inject;
import javax.inject.Named;
import javax.inject.Provider;
import javax.inject.Singleton;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.ArtifactUtils;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.ModelBase;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginContainer;
import org.apache.maven.model.PluginManagement;
import org.apache.maven.model.ReportPlugin;
import org.apache.maven.model.Reporting;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.artifact.ProjectArtifactMetadata;
import org.eclipse.aether.DefaultRepositoryCache;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.ArtifactProperties;
import org.eclipse.aether.artifact.ArtifactType;
import org.eclipse.aether.artifact.ArtifactTypeRegistry;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.CollectResult;
import org.eclipse.aether.collection.DependencyCollectionException;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.DependencyFilter;
import org.eclipse.aether.installation.InstallRequest;
import org.eclipse.aether.installation.InstallationException;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.repository.RepositoryPolicy;
import org.eclipse.aether.resolution.ArtifactDescriptorException;
import org.eclipse.aether.resolution.ArtifactDescriptorRequest;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.aether.resolution.VersionRangeRequest;
import org.eclipse.aether.resolution.VersionRangeResolutionException;
import org.eclipse.aether.resolution.VersionRangeResult;
import org.eclipse.aether.util.artifact.ArtifactIdUtils;
import org.eclipse.aether.util.artifact.JavaScopes;
import org.eclipse.aether.util.artifact.SubArtifact;
import org.eclipse.aether.util.filter.DependencyFilterUtils;
import org.eclipse.aether.util.graph.visitor.PreorderNodeListGenerator;
import org.eclipse.aether.version.Version;

/**
 * Helper class for using Resolver API.
 */
@Named
@Singleton
public class ResolverUtil {

    private final RepositorySystem repositorySystem;

    private final Provider<MavenSession> mavenSessionProvider;

    @Inject
    public ResolverUtil(RepositorySystem repositorySystem, Provider<MavenSession> mavenSessionProvider) {
        this.repositorySystem = repositorySystem;
        this.mavenSessionProvider = mavenSessionProvider;
    }

    /**
     * Returns a copy of the current repository session using the supplied local repository directory.
     *
     * @param localRepositoryDirectory alternate local repository directory
     * @return repository system session
     */
    public RepositorySystemSession localRepositorySession(File localRepositoryDirectory) {
        Objects.requireNonNull(localRepositoryDirectory, "localRepositoryDirectory");
        RepositorySystemSession repositorySystemSession =
                mavenSessionProvider.get().getRepositorySession();
        String contentType = repositorySystemSession
                .getLocalRepositoryManager()
                .getRepository()
                .getContentType();
        if ("enhanced".equals(contentType)) {
            contentType = "default";
        }

        DefaultRepositorySystemSession newSession = new DefaultRepositorySystemSession(repositorySystemSession);
        newSession.setCache(new DefaultRepositoryCache());
        newSession.setLocalRepositoryManager(repositorySystem.newLocalRepositoryManager(
                newSession, new LocalRepository(localRepositoryDirectory, contentType)));
        return newSession;
    }

    /**
     * Installs an artifact into the local repository associated with the supplied repository session.
     *
     * @param artifact artifact to install
     * @param repositorySystemSession repository session containing the target local repository
     * @throws InstallationException if the artifact could not be installed
     */
    public void installArtifact(
            org.apache.maven.artifact.Artifact artifact, RepositorySystemSession repositorySystemSession)
            throws InstallationException {
        Artifact resolverArtifact = RepositoryUtils.toArtifact(artifact);
        InstallRequest installRequest = new InstallRequest().addArtifact(resolverArtifact);
        artifact.getMetadataList().stream()
                .filter(ProjectArtifactMetadata.class::isInstance)
                .map(ProjectArtifactMetadata.class::cast)
                .map(metadata -> new SubArtifact(resolverArtifact, "", "pom").setFile(metadata.getFile()))
                .forEach(installRequest::addArtifact);
        repositorySystem.install(repositorySystemSession, installRequest);
    }

    /**
     * Collects the transitive dependencies using the current project's dependency management.
     *
     * @param dependency a dependency for collections
     * @return a resolved dependencies collection
     */
    public Collection<Dependency> collectDependencies(Dependency dependency) throws DependencyCollectionException {

        MavenSession session = mavenSessionProvider.get();

        CollectRequest request =
                new CollectRequest(null, session.getCurrentProject().getRemoteProjectRepositories());
        request.addDependency(dependency);
        ArtifactTypeRegistry artifactTypeRegistry =
                session.getRepositorySession().getArtifactTypeRegistry();
        request.setManagedDependencies(
                Optional.ofNullable(session.getCurrentProject().getDependencyManagement())
                        .map(DependencyManagement::getDependencies)
                        .orElseGet(Collections::emptyList)
                        .stream()
                        .map(d -> RepositoryUtils.toDependency(d, artifactTypeRegistry))
                        // Preserve the exclusions supplied for the dependency being collected.
                        .map(d -> ArtifactIdUtils.equalsVersionlessId(d.getArtifact(), dependency.getArtifact())
                                ? d.setExclusions(dependency.getExclusions())
                                : d)
                        .collect(Collectors.toList()));

        CollectResult result = repositorySystem.collectDependencies(session.getRepositorySession(), request);

        PreorderNodeListGenerator nodeListGenerator = new PreorderNodeListGenerator();
        result.getRoot().accept(nodeListGenerator);
        return nodeListGenerator.getDependencies(true);
    }

    /**
     * Finds the systemPath of a system scoped dependency of the current project that is declared in the POM of another
     * dependency. The dependencies are collected in one graph, as Maven does for the project, because the systemPath
     * depends on which declaration wins. No artifact is downloaded.
     *
     * @param artifact the system scoped artifact
     * @return the systemPath, or {@code null} if the graph has no systemPath for the artifact
     * @throws DependencyCollectionException if the graph cannot be collected
     */
    public String findTransitiveSystemPath(org.apache.maven.artifact.Artifact artifact)
            throws DependencyCollectionException {
        MavenSession session = mavenSessionProvider.get();
        MavenProject project = session.getCurrentProject();
        ArtifactTypeRegistry typeRegistry = session.getRepositorySession().getArtifactTypeRegistry();

        CollectRequest request = new CollectRequest();
        request.setRootArtifact(RepositoryUtils.toArtifact(project.getArtifact()));
        request.setRepositories(project.getRemoteProjectRepositories());
        project.getDependencies().forEach(d -> request.addDependency(RepositoryUtils.toDependency(d, typeRegistry)));
        if (project.getDependencyManagement() != null) {
            project.getDependencyManagement()
                    .getDependencies()
                    .forEach(d -> request.addManagedDependency(RepositoryUtils.toDependency(d, typeRegistry)));
        }

        PreorderNodeListGenerator nodes = new PreorderNodeListGenerator();
        repositorySystem
                .collectDependencies(session.getRepositorySession(), request)
                .getRoot()
                .accept(nodes);
        Artifact wanted = RepositoryUtils.toArtifact(artifact);
        for (Dependency dependency : nodes.getDependencies(true)) {
            String systemPath = dependency.getArtifact().getProperty(ArtifactProperties.LOCAL_PATH, null);
            if (systemPath != null && ArtifactIdUtils.equalsId(wanted, dependency.getArtifact())) {
                return systemPath;
            }
        }
        return null;
    }

    /**
     * Resolve a given artifact.
     *
     * @param artifact     an artifact to resolve
     * @param repositories remote repositories list
     * @return resolved artifact
     * @throws ArtifactResolutionException if the artifact could not be resolved
     */
    public Artifact resolveArtifact(Artifact artifact, List<RemoteRepository> repositories)
            throws ArtifactResolutionException, ArtifactDescriptorException {
        MavenSession session = mavenSessionProvider.get();
        return resolveArtifact(artifact, repositories, session.getRepositorySession());
    }

    /**
     * Resolve a given artifact.
     *
     * @param artifact     an artifact to resolve
     * @param repositories remote repositories list
     * @param session      a repository system session
     * @return resolved artifact
     * @throws ArtifactResolutionException if the artifact could not be resolved
     */
    public Artifact resolveArtifact(
            Artifact artifact, List<RemoteRepository> repositories, RepositorySystemSession session)
            throws ArtifactResolutionException, ArtifactDescriptorException {

        ArtifactDescriptorResult artifactDescriptorResult = repositorySystem.readArtifactDescriptor(
                session, new ArtifactDescriptorRequest(artifact, repositories, null));

        return resolveArtifactDirectly(artifactDescriptorResult.getArtifact(), repositories, session);
    }

    /**
     * Resolve several artifacts at their exact coordinates, without reading their descriptors. Reactor artifacts are
     * found through the workspace reader of the current repository session.
     *
     * @param artifacts    artifacts to resolve
     * @param repositories remote repositories list
     * @return one result per artifact, in the order of {@code artifacts}
     * @throws ArtifactResolutionException if any artifact could not be resolved; {@link
     *                                     ArtifactResolutionException#getResults()} then holds one result per artifact
     */
    public List<ArtifactResult> resolveArtifacts(Collection<Artifact> artifacts, List<RemoteRepository> repositories)
            throws ArtifactResolutionException {
        List<ArtifactRequest> requests = artifacts.stream()
                .map(artifact -> new ArtifactRequest(artifact, repositories, null))
                .collect(Collectors.toList());
        return repositorySystem.resolveArtifacts(mavenSessionProvider.get().getRepositorySession(), requests);
    }

    /**
     * Tells whether the POM of an artifact can be resolved.
     *
     * @param artifact the artifact
     * @param repositories the repositories to look in
     * @return {@code true} if the local repository or one of the repositories has the POM
     */
    public boolean isPomAvailable(Artifact artifact, List<RemoteRepository> repositories) {
        Artifact pom =
                new DefaultArtifact(artifact.getGroupId(), artifact.getArtifactId(), "pom", artifact.getVersion());
        try {
            resolveArtifacts(Collections.singletonList(pom), repositories);
            return true;
        } catch (ArtifactResolutionException e) {
            return false;
        }
    }

    /**
     * Resolve the version range of a given artifact to the highest version in the range.
     *
     * @param artifact     an artifact with a version range as its version
     * @param repositories remote repositories list
     * @param session      a repository system session
     * @return the artifact with the highest version of the range as its version
     * @throws VersionRangeResolutionException if the range could not be resolved or contains no version
     */
    public Artifact resolveVersionRange(
            Artifact artifact, List<RemoteRepository> repositories, RepositorySystemSession session)
            throws VersionRangeResolutionException {
        VersionRangeResult result =
                repositorySystem.resolveVersionRange(session, new VersionRangeRequest(artifact, repositories, null));
        Version highest = result.getHighestVersion();
        if (highest == null) {
            throw new VersionRangeResolutionException(
                    result, "No version of " + artifact + " matches the range " + artifact.getVersion());
        }
        return artifact.setVersion(highest.toString());
    }

    /**
     * Resolve a given artifact, falling back to its original coordinates when its descriptor cannot be read.
     *
     * @param artifact     an artifact to resolve
     * @param repositories remote repositories list
     * @param session      a repository system session
     * @return resolved artifact
     * @throws ArtifactResolutionException if the artifact could not be resolved
     */
    public Artifact resolveArtifactWithFallback(
            Artifact artifact, List<RemoteRepository> repositories, RepositorySystemSession session)
            throws ArtifactResolutionException {
        try {
            return resolveArtifact(artifact, repositories, session);
        } catch (ArtifactDescriptorException descriptorException) {
            try {
                return resolveArtifactDirectly(artifact, repositories, session);
            } catch (ArtifactResolutionException resolutionException) {
                resolutionException.addSuppressed(descriptorException);
                throw resolutionException;
            }
        }
    }

    private Artifact resolveArtifactDirectly(
            Artifact artifact, List<RemoteRepository> repositories, RepositorySystemSession session)
            throws ArtifactResolutionException {
        ArtifactRequest request = new ArtifactRequest(artifact, repositories, null);
        ArtifactResult result = repositorySystem.resolveArtifact(session, request);
        return result.getArtifact();
    }

    /**
     * Resolve given plugin artifact.
     *
     * @param plugin a plugin to resolve
     * @return resolved artifact
     * @throws ArtifactResolutionException if the artifact could not be resolved
     */
    public Artifact resolvePlugin(Plugin plugin) throws ArtifactResolutionException, ArtifactDescriptorException {
        MavenSession session = mavenSessionProvider.get();
        Artifact artifact = toArtifact(plugin);
        List<RemoteRepository> repositories =
                new ArrayList<>(session.getCurrentProject().getRemotePluginRepositories());
        return this.<ArtifactResolutionException, ArtifactDescriptorException>resolveOnce(
                        Arrays.asList("plugin", artifact, repositories),
                        () -> Collections.singletonList(resolveArtifact(artifact, repositories)))
                .get(0);
    }

    /**
     * Resolve transitive dependencies for artifact.
     *
     * @param artifact     an artifact to resolve
     * @param repositories remote repositories list
     * @return list of transitive dependencies for artifact
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependencies(Artifact artifact, List<RemoteRepository> repositories)
            throws DependencyResolutionException {
        return resolveDependencies(artifact, null, repositories);
    }

    /**
     * Resolve an artifact that is named by its coordinates alone, that is, without a project, and optionally its
     * transitive dependencies of the runtime classpath. The artifact is resolved as for a project that depends on
     * it: its test and provided dependencies, its optional ones and its {@code system} ones are left out, and both
     * the versions and the order of the dependencies follow the dependency management rules of the running Maven.
     * The result can therefore differ from {@code dependency:get -Dtransitive}, which resolves the artifact as the
     * root of the graph.
     *
     * @param artifact     an artifact to resolve
     * @param repositories remote repositories list
     * @param transitive   whether to resolve the dependencies of the artifact as well
     * @return the resolved artifacts, each with its file set. The artifact itself comes first, followed by its
     *         dependencies in the order in which the resolver of the running Maven returns them, which may differ
     *         between Maven versions. With {@code transitive} set to {@code false} the list holds the artifact only.
     * @throws ArtifactResolutionException   if the artifact could not be resolved
     * @throws ArtifactDescriptorException   if the descriptor of the artifact could not be read
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveArtifactAndDependencies(
            Artifact artifact, List<RemoteRepository> repositories, boolean transitive)
            throws ArtifactResolutionException, ArtifactDescriptorException, DependencyResolutionException {
        if (transitive) {
            return resolveArtifactAndDependencies(
                    artifact,
                    repositories,
                    DependencyFilterUtils.classpathFilter(JavaScopes.RUNTIME),
                    mavenSessionProvider.get().getRepositorySession());
        }
        return Collections.singletonList(resolveArtifact(artifact, repositories));
    }

    /**
     * Resolve an artifact and its transitive dependencies as for a project that depends on it, keeping the
     * dependencies that the filter accepts.
     *
     * @param artifact         an artifact to resolve
     * @param repositories     remote repositories list
     * @param dependencyFilter dependency filter, or {@code null}; it is applied to the artifact itself as well
     * @param session          a repository system session
     * @return the resolved artifacts, the artifact itself first, as for
     *         {@link #resolveArtifactAndDependencies(Artifact, List, boolean)}
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveArtifactAndDependencies(
            Artifact artifact,
            List<RemoteRepository> repositories,
            DependencyFilter dependencyFilter,
            RepositorySystemSession session)
            throws DependencyResolutionException {
        return resolveArtifactsAndDependencies(
                Collections.singletonList(artifact), repositories, dependencyFilter, session);
    }

    /**
     * Resolve several artifacts named by their coordinates alone, together with their transitive dependencies, in
     * one dependency graph. Each artifact is a direct dependency of a rootless request, as if a project declared all
     * of them, so a dependency they share is resolved to a single version by the usual mediation rules.
     *
     * @param artifacts        the artifacts to resolve
     * @param repositories     remote repositories list
     * @param dependencyFilter dependency filter, or {@code null}; it is applied to the artifacts themselves as well
     * @param session          a repository system session
     * @return the resolved artifacts
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveArtifactsAndDependencies(
            List<Artifact> artifacts,
            List<RemoteRepository> repositories,
            DependencyFilter dependencyFilter,
            RepositorySystemSession session)
            throws DependencyResolutionException {
        // The artifacts are direct dependencies of a rootless request, so the session's selectors treat their own
        // dependencies as transitive ones: test, provided and optional dependencies stay out.
        List<Dependency> dependencies = artifacts.stream()
                .map(artifact -> new Dependency(artifact, null))
                .collect(Collectors.toList());
        CollectRequest collectRequest = new CollectRequest(dependencies, null, repositories);
        DependencyResult result =
                repositorySystem.resolveDependencies(session, new DependencyRequest(collectRequest, dependencyFilter));
        return result.getArtifactResults().stream()
                .map(ArtifactResult::getArtifact)
                .collect(Collectors.toList());
    }

    /**
     * Resolve transitive dependencies for artifact.
     *
     * @param artifact an artifact to resolve
     * @param dependencies a list of additional dependencies for artifact
     * @param repositories remote repositories list
     * @return list of transitive dependencies for artifact
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependencies(
            Artifact artifact, List<Dependency> dependencies, List<RemoteRepository> repositories)
            throws DependencyResolutionException {
        MavenSession session = mavenSessionProvider.get();

        CollectRequest collectRequest = new CollectRequest(new Dependency(artifact, null), dependencies, repositories);
        DependencyRequest request = new DependencyRequest(collectRequest, null);

        DependencyResult result = repositorySystem.resolveDependencies(session.getRepositorySession(), request);
        return result.getArtifactResults().stream()
                .map(ArtifactResult::getArtifact)
                .collect(Collectors.toList());
    }

    /**
     * Resolve transitive dependencies for artifact with managed dependencies.
     *
     * @param rootArtifact a root artifact to resolve
     * @param dependencies a list of dependencies for artifact
     * @param managedDependencies  a list of managed dependencies for artifact
     * @param remoteProjectRepositories remote repositories list
     * @return Resolved dependencies
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependenciesForArtifact(
            Artifact rootArtifact,
            List<Dependency> dependencies,
            List<Dependency> managedDependencies,
            List<RemoteRepository> remoteProjectRepositories)
            throws DependencyResolutionException {
        CollectRequest collectRequest =
                new CollectRequest(dependencies, managedDependencies, remoteProjectRepositories);
        collectRequest.setRootArtifact(rootArtifact);
        return resolveDependencies(collectRequest, null);
    }

    /**
     * Resolve transitive dependencies for artifact with managed dependencies.
     *
     * @param rootArtifact a root artifact to resolve
     * @param dependencies a list of dependencies for artifact
     * @param managedDependencies a list of managed dependencies for artifact
     * @param remoteProjectRepositories remote repositories list
     * @param dependencyFilter dependency filter, or {@code null}
     * @return Resolved dependencies
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependenciesForArtifact(
            Artifact rootArtifact,
            List<Dependency> dependencies,
            List<Dependency> managedDependencies,
            List<RemoteRepository> remoteProjectRepositories,
            DependencyFilter dependencyFilter)
            throws DependencyResolutionException {
        // The root is set as an artifact rather than as a dependency: a root dependency makes the session's
        // DependencySelector treat the project's direct dependencies as transitive and drop provided and test ones.
        CollectRequest collectRequest =
                new CollectRequest(dependencies, managedDependencies, remoteProjectRepositories);
        collectRequest.setRootArtifact(rootArtifact);
        return resolveDependencies(collectRequest, dependencyFilter);
    }

    /**
     * Resolve the dependencies described by a collection request, applying the filter to the dependency graph.
     *
     * @param collectRequest the dependencies and root to collect
     * @param dependencyFilter dependency filter, or {@code null}
     * @return resolved dependencies
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependencies(CollectRequest collectRequest, DependencyFilter dependencyFilter)
            throws DependencyResolutionException {
        MavenSession session = mavenSessionProvider.get();
        DependencyRequest request = new DependencyRequest(collectRequest, dependencyFilter);
        DependencyResult result = repositorySystem.resolveDependencies(session.getRepositorySession(), request);
        return result.getArtifactResults().stream()
                .map(ArtifactResult::getArtifact)
                .collect(Collectors.toList());
    }

    /**
     * Resolve transitive dependencies for plugin.
     *
     * @param plugin a plugin to resolve
     * @param dependencyFilter a filter to apply to plugin dependencies
     * @return list of transitive dependencies for plugin
     * @throws DependencyResolutionException if the dependency tree could not be built or any dependency artifact could
     *                                       not be resolved
     */
    public List<Artifact> resolveDependencies(
            final Plugin plugin, Predicate<org.apache.maven.model.Dependency> dependencyFilter)
            throws DependencyResolutionException {

        MavenSession session = mavenSessionProvider.get();

        org.eclipse.aether.artifact.Artifact artifact = toArtifact(plugin);
        List<Dependency> pluginDependencies = plugin.getDependencies().stream()
                .filter(dependencyFilter)
                .map(d -> RepositoryUtils.toDependency(
                        d, session.getRepositorySession().getArtifactTypeRegistry()))
                .collect(Collectors.toList());

        List<RemoteRepository> repositories =
                new ArrayList<>(session.getCurrentProject().getRemoteProjectRepositories());

        return resolveOnce(
                Arrays.asList("dependencies", artifact, pluginDependencies, repositories),
                () -> resolveDependencies(artifact, pluginDependencies, repositories));
    }

    /**
     * Returns the result of an earlier equal request of this build, or runs the resolution. The results are kept in
     * the data of the repository session, so modules share them and nothing outlives the build. Failures are not
     * kept, and neither are results with a reactor artifact, whose file changes as the build progresses. A result is
     * resolved again when one of its files is gone, for example after {@code purge-local-repository} in a later module.
     */
    @SuppressWarnings("unchecked")
    private <X extends Exception, Y extends Exception> List<Artifact> resolveOnce(
            List<Object> request, Resolution<X, Y> resolution) throws X, Y {
        MavenSession session = mavenSessionProvider.get();
        Map<List<Object>, ResolvedRequest> requests = (Map<List<Object>, ResolvedRequest>)
                session.getRepositorySession().getData().computeIfAbsent(ResolvedRequest.class, ConcurrentHashMap::new);
        ResolvedRequest resolved = requests.computeIfAbsent(request, key -> new ResolvedRequest());
        // parallel builds: one thread resolves a request, the others wait for its result
        synchronized (resolved) {
            if (resolved.artifacts != null
                    && resolved.artifacts.stream().map(Artifact::getFile).allMatch(File::exists)) {
                return new ArrayList<>(resolved.artifacts);
            }
            List<Artifact> artifacts = resolution.resolve();
            Set<String> reactor = session.getAllProjects().stream()
                    .map(p -> ArtifactUtils.key(p.getGroupId(), p.getArtifactId(), p.getVersion()))
                    .collect(Collectors.toSet());
            if (artifacts.stream()
                    .noneMatch(a -> reactor.contains(
                            ArtifactUtils.key(a.getGroupId(), a.getArtifactId(), a.getBaseVersion())))) {
                resolved.artifacts = new ArrayList<>(artifacts);
            }
            return artifacts;
        }
    }

    private static final class ResolvedRequest {
        private List<Artifact> artifacts;
    }

    @FunctionalInterface
    private interface Resolution<X extends Exception, Y extends Exception> {
        List<Artifact> resolve() throws X, Y;
    }

    private Artifact toArtifact(Plugin plugin) {
        MavenSession session = mavenSessionProvider.get();
        return new DefaultArtifact(
                plugin.getGroupId(),
                plugin.getArtifactId(),
                null,
                "jar",
                plugin.getVersion(),
                session.getRepositorySession().getArtifactTypeRegistry().get("maven-plugin"));
    }

    /**
     * Prepare a remote repositories list for given descriptions.
     *
     * @param repositories remote repositories descriptions
     * @return a list of remote repositories
     */
    public List<RemoteRepository> remoteRepositories(List<String> repositories) {
        if (repositories == null || repositories.isEmpty()) {
            return remoteRepositories(repositories, null);
        }
        MavenSession mavenSession = mavenSessionProvider.get();
        String updatePolicy =
                mavenSession.getRequest().isUpdateSnapshots() ? RepositoryPolicy.UPDATE_POLICY_ALWAYS : null;
        return remoteRepositories(repositories, updatePolicy);
    }

    /**
     * Prepare a remote repositories list for given descriptions and update policy.
     *
     * @param repositories remote repositories descriptions
     * @param updatePolicy repository update policy, or {@code null} to use the Resolver default
     * @return a list of remote repositories
     */
    public List<RemoteRepository> remoteRepositories(List<String> repositories, String updatePolicy) {
        MavenSession mavenSession = mavenSessionProvider.get();
        List<RemoteRepository> projectRepositories =
                mavenSession.getCurrentProject().getRemoteProjectRepositories();
        if (repositories == null || repositories.isEmpty()) {
            return projectRepositories;
        }

        List<RemoteRepository> repositoriesList = repositories.stream()
                .map(repository -> prepareRemoteRepository(repository, updatePolicy))
                .collect(Collectors.toList());
        repositoriesList =
                repositorySystem.newResolutionRepositories(mavenSession.getRepositorySession(), repositoriesList);

        List<RemoteRepository> result = new ArrayList<>(projectRepositories);
        result.addAll(repositoriesList);
        return result;
    }

    // protected for testing purpose
    protected RemoteRepository prepareRemoteRepository(String repository) {
        String[] items = parseRemoteRepository(repository);
        MavenSession mavenSession = mavenSessionProvider.get();
        String updatePolicy =
                mavenSession.getRequest().isUpdateSnapshots() ? RepositoryPolicy.UPDATE_POLICY_ALWAYS : null;
        return prepareRemoteRepository(repository, items, updatePolicy);
    }

    // protected for testing purpose
    protected RemoteRepository prepareRemoteRepository(String repository, String updatePolicy) {
        return prepareRemoteRepository(repository, parseRemoteRepository(repository), updatePolicy);
    }

    private String[] parseRemoteRepository(String repository) {
        String[] items = Objects.requireNonNull(repository, "repository must be not null")
                .split("::");
        if (items.length > 3) {
            throw new IllegalArgumentException("Invalid repository: " + repository);
        }
        return items;
    }

    private RemoteRepository prepareRemoteRepository(String repository, String[] items, String updatePolicy) {
        String id = "temp";
        String type = null;
        String url;
        switch (items.length) {
            case 3:
                id = items[0].trim();
                type = items[1].trim();
                url = items[2].trim();
                break;
            case 2:
                id = items[0].trim();
                url = items[1].trim();
                break;
            case 1:
                url = items[0].trim();
                break;
            default:
                throw new IllegalArgumentException("Invalid repository: " + repository);
        }

        if (type == null || type.isEmpty()) {
            type = "default";
        }

        MavenSession mavenSession = mavenSessionProvider.get();
        RepositorySystemSession repositorySession = mavenSession.getRepositorySession();

        String checksumPolicy = repositorySession.getChecksumPolicy();
        if (checksumPolicy == null) {
            checksumPolicy = RepositoryPolicy.CHECKSUM_POLICY_WARN;
        }
        RepositoryPolicy repositoryPolicy = new RepositoryPolicy(true, updatePolicy, checksumPolicy);

        RemoteRepository.Builder builder = new RemoteRepository.Builder(id, type, url);
        builder.setReleasePolicy(repositoryPolicy);
        builder.setSnapshotPolicy(repositoryPolicy);

        return builder.build();
    }

    /**
     * Create an artifact based on configuration from Mojo.
     *
     * @param paramArtifact an artifact configuration
     * @return new artifact
     */
    public Artifact createArtifactFromParams(ParamArtifact paramArtifact) {
        Objects.requireNonNull(paramArtifact);
        if (paramArtifact.getArtifact() != null) {
            return createArtifactFromString(paramArtifact);
        } else {
            ArtifactType artifactType = getArtifactType(paramArtifact.getPackaging());
            return new DefaultArtifact(
                    paramArtifact.getGroupId(),
                    paramArtifact.getArtifactId(),
                    paramArtifact.getClassifier(),
                    artifactType.getExtension(),
                    paramArtifact.getVersion(),
                    artifactType);
        }
    }

    private Artifact createArtifactFromString(ParamArtifact paramArtifact) {
        String artifact = paramArtifact.getArtifact();
        ArtifactCoordinates coordinates = ArtifactCoordinates.parse(artifact.split(":"), artifact);

        ArtifactType artifactType = getArtifactType(
                coordinates.getPackaging() != null ? coordinates.getPackaging() : paramArtifact.getPackaging());
        String classifier =
                coordinates.getClassifier() != null ? coordinates.getClassifier() : paramArtifact.getClassifier();

        return new DefaultArtifact(
                coordinates.getGroupId(),
                coordinates.getArtifactId(),
                classifier,
                artifactType.getExtension(),
                coordinates.getVersion(),
                artifactType);
    }

    private ArtifactType getArtifactType(String packaging) {
        ArtifactTypeRegistry artifactTypeRegistry =
                mavenSessionProvider.get().getRepositorySession().getArtifactTypeRegistry();
        return artifactTypeRegistry.get(packaging != null ? packaging : "jar");
    }

    /**
     * Retrieve all plugins used in a project either in the build, plugin management, or reporting section.
     *
     * @param project a maven project
     * @return a collection of plugins
     */
    public Collection<Plugin> getProjectPlugins(MavenProject project) {
        List<Plugin> reportPlugins = Optional.ofNullable(project.getModel())
                .map(ModelBase::getReporting)
                .map(Reporting::getPlugins)
                .orElse(Collections.emptyList())
                .stream()
                .map(p -> toPlugin(p, project))
                .collect(Collectors.toList());

        List<Plugin> projectPlugins = project.getBuild().getPlugins();

        List<Plugin> managementPlugins = Optional.ofNullable(project.getPluginManagement())
                .map(PluginManagement::getPlugins)
                .orElse(Collections.emptyList());

        LinkedHashSet<Plugin> result = new LinkedHashSet<>(reportPlugins.size() + projectPlugins.size());
        result.addAll(reportPlugins);
        result.addAll(projectPlugins);
        result.addAll(managementPlugins);
        return result;
    }

    private Plugin toPlugin(ReportPlugin reportPlugin, MavenProject project) {
        // first look in the pluginManagement section
        Plugin plugin = Optional.ofNullable(project.getBuild().getPluginManagement())
                .map(PluginContainer::getPluginsAsMap)
                .orElseGet(Collections::emptyMap)
                .get(reportPlugin.getKey());

        if (plugin == null) {
            plugin = project.getBuild().getPluginsAsMap().get(reportPlugin.getKey());
        }

        if (plugin == null) {
            plugin = new Plugin();
            plugin.setGroupId(reportPlugin.getGroupId());
            plugin.setArtifactId(reportPlugin.getArtifactId());
            plugin.setVersion(reportPlugin.getVersion());
        } else {
            // override the version with the one from the report plugin if specified
            if (reportPlugin.getVersion() != null) {
                plugin.setVersion(reportPlugin.getVersion());
            }
        }

        if (plugin.getVersion() == null) {
            plugin.setVersion("RELEASE");
        }

        return plugin;
    }
}
