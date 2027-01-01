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
package org.apache.maven.plugins.dependency.resolvers;

import javax.inject.Inject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.dependency.fromDependencies.AbstractDependencyFilterMojo;
import org.apache.maven.plugins.dependency.utils.AnnotationProcessorPaths;
import org.apache.maven.plugins.dependency.utils.DependencyUtil;
import org.apache.maven.plugins.dependency.utils.ResolverUtil;
import org.apache.maven.plugins.dependency.utils.filters.GroupIdFilter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.shared.artifact.filter.collection.ArtifactFilterException;
import org.apache.maven.shared.artifact.filter.collection.ArtifactIdFilter;
import org.apache.maven.shared.artifact.filter.collection.ArtifactsFilter;
import org.apache.maven.shared.artifact.filter.collection.ClassifierFilter;
import org.apache.maven.shared.artifact.filter.collection.FilterArtifacts;
import org.apache.maven.shared.artifact.filter.collection.ScopeFilter;
import org.apache.maven.shared.artifact.filter.collection.TypeFilter;
import org.eclipse.aether.artifact.ArtifactTypeRegistry;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.graph.DependencyFilter;
import org.eclipse.aether.resolution.ArtifactDescriptorException;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyResolutionException;
import org.eclipse.aether.util.filter.AndDependencyFilter;
import org.sonatype.plexus.build.incremental.BuildContext;

import static java.util.Optional.ofNullable;

/**
 * Goal that resolves all project dependencies, including plugins and reports and their dependencies. It also
 * resolves the {@code annotationProcessorPaths} configured for the {@code maven-compiler-plugin}, in the plugin
 * configuration and in each execution, together with their transitive dependencies. The scope filters of this goal
 * treat these paths as compile scope dependencies.
 * <p>
 * This goal accepts the following parameters of the other dependency goals and ignores them: {@code classifier},
 * {@code type}, {@code overWriteReleases}, {@code overWriteSnapshots}, {@code overWriteIfNewer},
 * {@code markersDirectory}, {@code prependGroupId} and {@code graphRoots}.
 * </p>
 *
 * @author <a href="mailto:brianf@apache.org">Brian Fox</a>
 * @author Maarten Mulders
 * @author Lisa Hardy
 * @since 2.0
 */
@Mojo(name = "go-offline", threadSafe = true)
public class GoOfflineMojo extends AbstractDependencyFilterMojo {

    /**
     * Don't resolve plugins and artifacts that are in the current reactor.
     *
     * @since 2.7
     */
    @Parameter(property = "excludeReactor", defaultValue = "true")
    protected boolean excludeReactor;

    @Inject
    public GoOfflineMojo(
            MavenSession session,
            BuildContext buildContext,
            MavenProject project,
            ResolverUtil resolverUtil,
            ProjectBuilder projectBuilder,
            ArtifactHandlerManager artifactHandlerManager) {
        super(session, buildContext, project, resolverUtil, projectBuilder, artifactHandlerManager);
    }

    /**
     * Main entry into mojo. Gets the list of dependencies, resolves all that are not in the Reactor, and iterates
     * through displaying the resolved versions.
     *
     * @throws MojoExecutionException with a message if an error occurs
     */
    @Override
    protected void doExecute() throws MojoExecutionException {

        try {
            final Set<Plugin> plugins = getProjectPlugins();

            for (Plugin plugin : plugins) {
                org.eclipse.aether.artifact.Artifact artifact =
                        getResolverUtil().resolvePlugin(plugin);

                logMessage("Resolved plugin: "
                        + DependencyUtil.getFormattedFileName(RepositoryUtils.toArtifact(artifact), false));
                if (!excludeTransitive) {
                    logMessage("Resolved plugin dependency:");
                    List<org.eclipse.aether.artifact.Artifact> artifacts =
                            getResolverUtil().resolveDependencies(plugin, getDependencyFilter());
                    for (org.eclipse.aether.artifact.Artifact a : artifacts) {
                        logMessage(
                                "      " + DependencyUtil.getFormattedFileName(RepositoryUtils.toArtifact(a), false));
                    }
                }
            }

            final List<org.eclipse.aether.artifact.Artifact> dependencies = resolveDependencyArtifacts();

            for (org.eclipse.aether.artifact.Artifact artifact : dependencies) {
                logMessage("Resolved dependency: "
                        + DependencyUtil.getFormattedFileName(RepositoryUtils.toArtifact(artifact), false));
            }

            for (org.eclipse.aether.artifact.Artifact artifact : resolveAnnotationProcessorPaths()) {
                logMessage("Resolved annotation processor path: "
                        + DependencyUtil.getFormattedFileName(RepositoryUtils.toArtifact(artifact), false));
            }

        } catch (ArtifactFilterException
                | ArtifactResolutionException
                | DependencyResolutionException
                | ArtifactDescriptorException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }
    }

    private Predicate<Dependency> getDependencyFilter() {
        if (excludeReactor) {
            return new ExcludeReactorProjectsDependencyFilter(session.getProjects());
        } else {
            return __ -> true;
        }
    }

    private void logMessage(String message) {
        if (isSilent()) {
            getLog().debug(message);
        } else {
            getLog().info(message);
        }
    }

    /**
     * This method resolves the dependency artifacts from the project.
     *
     * @return lis of resolved dependency artifacts
     * @throws ArtifactFilterException in case of an error while filtering the artifacts
     * @throws DependencyResolutionException in case of an error while resolving the artifacts
     */
    protected List<org.eclipse.aether.artifact.Artifact> resolveDependencyArtifacts()
            throws ArtifactFilterException, DependencyResolutionException {
        Collection<Dependency> dependencies = getProject().getDependencies();

        dependencies = filterDependencies(dependencies);

        Predicate<Dependency> excludeReactorProjectsDependencyFilter = d -> true;
        if (this.excludeReactor) {
            excludeReactorProjectsDependencyFilter = new ExcludeReactorProjectsDependencyFilter(session.getProjects());
        }

        ArtifactTypeRegistry artifactTypeRegistry =
                session.getRepositorySession().getArtifactTypeRegistry();

        List<org.eclipse.aether.graph.Dependency> dependableCoordinates = dependencies.stream()
                .filter(excludeReactorProjectsDependencyFilter)
                .map(d -> RepositoryUtils.toDependency(d, artifactTypeRegistry))
                .collect(Collectors.toList());

        List<org.eclipse.aether.graph.Dependency> managedDependencies = managedDependencies(artifactTypeRegistry);

        DependencyFilter graphFilter = null;
        if (this.excludeReactor) {
            graphFilter = new ExcludeReactorProjectsGraphDependencyFilter(session.getProjects());
        }

        if (excludeTransitive) {
            // only direct dependencies have the root node as their single parent
            graphFilter = AndDependencyFilter.newInstance(graphFilter, (node, parents) -> parents.size() == 1);
        }

        CollectRequest collectRequest = new CollectRequest(
                dependableCoordinates, managedDependencies, getProject().getRemoteProjectRepositories());
        collectRequest.setRootArtifact(RepositoryUtils.toArtifact(getProject().getArtifact()));
        return getResolverUtil().resolveDependencies(collectRequest, graphFilter);
    }

    /**
     * Resolves the {@code annotationProcessorPaths} of the {@code maven-compiler-plugin}, which Maven 3 resolves
     * only when it compiles. Each configuration of the compiler plugin is resolved on its own, as the compiler does,
     * and the results are merged. The artifact filters of this goal apply to the paths; the transitive dependencies
     * of a path are resolved unless {@code excludeTransitive} is set.
     */
    private List<org.eclipse.aether.artifact.Artifact> resolveAnnotationProcessorPaths()
            throws ArtifactFilterException, ArtifactResolutionException, DependencyResolutionException {
        Set<String> warnings = new LinkedHashSet<>();
        List<AnnotationProcessorPaths.Group> groups = AnnotationProcessorPaths.collect(
                getProject().getBuild().getPlugins(), getProject().getDependencyManagement(), warnings::add);
        warnings.forEach(getLog()::warn);

        ArtifactTypeRegistry artifactTypeRegistry =
                session.getRepositorySession().getArtifactTypeRegistry();
        Map<String, org.eclipse.aether.artifact.Artifact> result = new LinkedHashMap<>();
        for (AnnotationProcessorPaths.Group group : groups) {
            List<org.eclipse.aether.graph.Dependency> coordinates = new ArrayList<>();
            for (Dependency path : group.getPaths()) {
                if (!filterDependencies(Collections.singletonList(path)).isEmpty()) {
                    coordinates.add(RepositoryUtils.toDependency(path, artifactTypeRegistry));
                }
            }
            if (coordinates.isEmpty()) {
                continue;
            }
            List<org.eclipse.aether.artifact.Artifact> resolved;
            if (excludeTransitive) {
                resolved = getResolverUtil()
                        .resolveArtifacts(
                                coordinates.stream()
                                        .map(org.eclipse.aether.graph.Dependency::getArtifact)
                                        .collect(Collectors.toList()),
                                getProject().getRemoteProjectRepositories())
                        .stream()
                        .map(ArtifactResult::getArtifact)
                        .collect(Collectors.toList());
            } else {
                resolved = getResolverUtil()
                        .resolveDependenciesForArtifact(
                                RepositoryUtils.toArtifact(getProject().getArtifact()),
                                coordinates,
                                group.isUseDependencyManagement() ? managedDependencies(artifactTypeRegistry) : null,
                                getProject().getRemoteProjectRepositories());
            }
            for (org.eclipse.aether.artifact.Artifact artifact : resolved) {
                result.putIfAbsent(artifact.toString(), artifact);
            }
        }
        return new ArrayList<>(result.values());
    }

    private List<org.eclipse.aether.graph.Dependency> managedDependencies(ArtifactTypeRegistry artifactTypeRegistry) {
        return ofNullable(getProject().getDependencyManagement())
                .map(DependencyManagement::getDependencies)
                .map(list -> list.stream()
                        .map(d -> RepositoryUtils.toDependency(d, artifactTypeRegistry))
                        .collect(Collectors.toList()))
                .orElse(null);
    }

    /**
     * This method retrieve plugins list from the project.
     *
     * @return set of plugin used in project
     */
    private Set<Plugin> getProjectPlugins() {
        Predicate<Plugin> pluginsFilter = new PluginsIncludeExcludeFilter(
                toList(includeGroupIds),
                toList(excludeGroupIds),
                toList(includeArtifactIds),
                toList(excludeArtifactIds));

        Predicate<Plugin> reactorExclusionFilter = plugin -> true;
        if (excludeReactor) {
            reactorExclusionFilter = new PluginsReactorExcludeFilter(session.getProjects());
        }

        return getResolverUtil().getProjectPlugins(getProject()).stream()
                .filter(reactorExclusionFilter)
                .filter(pluginsFilter)
                .collect(Collectors.toSet());
    }

    private List<String> toList(String list) {
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }
        return Arrays.asList(DependencyUtil.cleanToBeTokenizedString(list).split(","));
    }

    /**
     * Applies the artifact filters of this goal to the given dependencies. The original dependencies are returned,
     * not copies rebuilt from their coordinates, so their exclusions, optional flag and system path are kept.
     */
    private List<Dependency> filterDependencies(Collection<Dependency> dependencies) throws ArtifactFilterException {
        // Copy first: on Maven 4 the model's lists can hand out a new wrapper on every iteration, which would defeat
        // the identity map below.
        List<Dependency> deps = new ArrayList<>(dependencies);
        Map<Dependency, Artifact> artifacts = new IdentityHashMap<>();
        for (Dependency dep : deps) {
            artifacts.put(
                    dep,
                    new DefaultArtifact(
                            dep.getGroupId(),
                            dep.getArtifactId(),
                            dep.getVersion(),
                            dep.getScope(),
                            dep.getType(),
                            dep.getClassifier(),
                            new DefaultArtifactHandler(dep.getType())));
        }

        Set<Artifact> selected = getArtifactsFilter().filter(new LinkedHashSet<>(artifacts.values()));

        return deps.stream()
                .filter(dep -> selected.contains(artifacts.get(dep)))
                .collect(Collectors.toList());
    }

    /**
     * @return {@link FilterArtifacts}
     */
    // TODO: refactor this to use Resolver API filters
    protected FilterArtifacts getArtifactsFilter() {
        final FilterArtifacts filter = new FilterArtifacts();

        if (excludeReactor) {
            filter.addFilter(new ExcludeReactorProjectsArtifactFilter(session.getProjects(), getLog()));
        }

        filter.addFilter(new ScopeFilter(
                DependencyUtil.cleanToBeTokenizedString(this.includeScope),
                DependencyUtil.cleanToBeTokenizedString(this.excludeScope)));

        filter.addFilter(new TypeFilter(
                DependencyUtil.cleanToBeTokenizedString(this.includeTypes),
                DependencyUtil.cleanToBeTokenizedString(this.excludeTypes)));

        filter.addFilter(new ClassifierFilter(
                DependencyUtil.cleanToBeTokenizedString(this.includeClassifiers),
                DependencyUtil.cleanToBeTokenizedString(this.excludeClassifiers)));

        filter.addFilter(new GroupIdFilter(
                DependencyUtil.cleanToBeTokenizedString(this.includeGroupIds),
                DependencyUtil.cleanToBeTokenizedString(this.excludeGroupIds),
                this.groupIdsExactMatch));

        filter.addFilter(new ArtifactIdFilter(
                DependencyUtil.cleanToBeTokenizedString(this.includeArtifactIds),
                DependencyUtil.cleanToBeTokenizedString(this.excludeArtifactIds)));

        return filter;
    }

    @Override
    protected ArtifactsFilter getMarkedArtifactFilter() {
        return null;
    }
}
