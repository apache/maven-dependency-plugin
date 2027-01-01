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

import javax.inject.Inject;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.ArtifactUtils;
import org.apache.maven.artifact.resolver.ArtifactResolutionException;
import org.apache.maven.artifact.resolver.filter.ArtifactFilter;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecution.Source;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.dependency.utils.ResolverUtil;
import org.apache.maven.project.MavenProject;
import org.apache.maven.shared.artifact.filter.resolve.AbstractFilter;
import org.apache.maven.shared.artifact.filter.resolve.AndFilter;
import org.apache.maven.shared.artifact.filter.resolve.Node;
import org.apache.maven.shared.artifact.filter.resolve.PatternExclusionsFilter;
import org.apache.maven.shared.artifact.filter.resolve.PatternInclusionsFilter;
import org.apache.maven.shared.artifact.filter.resolve.ScopeFilter;
import org.apache.maven.shared.artifact.filter.resolve.TransformableFilter;
import org.apache.maven.shared.artifact.filter.resolve.transform.ArtifactIncludeFilterTransformer;
import org.apache.maven.shared.artifact.filter.resolve.transform.EclipseAetherFilterTransformer;
import org.apache.maven.shared.utils.logging.MessageBuilder;
import org.apache.maven.shared.utils.logging.MessageUtils;
import org.eclipse.aether.artifact.ArtifactType;
import org.eclipse.aether.artifact.ArtifactTypeRegistry;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.DefaultDependencyNode;
import org.eclipse.aether.graph.DependencyFilter;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.repository.LocalRepositoryManager;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.resolution.ArtifactDescriptorException;
import org.eclipse.aether.resolution.DependencyResolutionException;

/**
 * When run on a project, remove the project dependencies from the local repository, and optionally re-resolve them.
 * Outside of a project, remove the manually given dependencies.
 *
 * @author jdcasey
 * @since 2.0
 */
@Mojo(name = "purge-local-repository", threadSafe = true, requiresProject = false)
public class PurgeLocalRepositoryMojo extends AbstractMojo {

    private static final String VERSION_FUZZINESS = "version";

    private static final String ARTIFACT_ID_FUZZINESS = "artifactId";

    private static final String GROUP_ID_FUZZINESS = "groupId";

    /**
     * The current Maven project.
     */
    private final MavenProject project;

    private final MavenSession session;

    private final ResolverUtil resolverUtil;

    /**
     * The Maven projects in the reactor.
     */
    @Parameter(defaultValue = "${reactorProjects}", readonly = true, required = true)
    private List<MavenProject> reactorProjects;

    /**
     * This mojo execution, used to determine if it was launched from the lifecycle or the command-line.
     */
    @Parameter(defaultValue = "${mojo}", required = true, readonly = true)
    private MojoExecution mojoExecution;

    /**
     * The list of dependencies in the form of groupId:artifactId which should BE deleted/purged from the local
     * repository. Note that using this parameter will deactivate the normal process for purging the current project
     * dependency tree. If this parameter is used, only the included artifacts will be purged. The manualIncludes
     * parameter should not be used in combination with the includes/excludes parameters.
     *
     * @since 2.6
     */
    @Parameter
    private List<String> manualIncludes;

    /**
     * Comma-separated list of groupId:artifactId entries, which should be used to manually include artifacts for
     * deletion. This is a command-line alternative to the <code>manualIncludes</code> parameter, since List parameters
     * are not currently compatible with CLI specification.
     *
     * @since 2.6
     */
    @Parameter(property = "manualInclude")
    private String manualInclude;

    /**
     * The list of dependencies in the form of groupId:artifactId which should BE deleted/refreshed.
     *
     * @since 2.6
     */
    @Parameter
    private List<String> includes;

    /**
     * Comma-separated list of groupId:artifactId entries, which should be used to include artifacts for
     * deletion/refresh. This is a command-line alternative to the <code>includes</code> parameter, which it
     * overrides. On the command line, use <code>-Dinclude</code> or, since 3.12.0, <code>-Dincludes</code>;
     * <code>-Dinclude</code> wins if both are set.
     *
     * @since 2.6
     */
    @Parameter(property = "include", defaultValue = "${includes}")
    private String include;

    /**
     * The list of dependencies in the form of groupId:artifactId which should NOT be deleted/refreshed.
     */
    @Parameter
    private List<String> excludes;

    /**
     * Comma-separated list of groupId:artifactId entries, which should be used to exclude artifacts from
     * deletion/refresh. This is a command-line alternative to the <code>excludes</code> parameter, which it
     * overrides. On the command line, use <code>-Dexclude</code> or, since 3.12.0, <code>-Dexcludes</code>;
     * <code>-Dexclude</code> wins if both are set.
     */
    @Parameter(property = "exclude", defaultValue = "${excludes}")
    private String exclude;

    /**
     * Whether to re-resolve the artifacts once they have been deleted from the local repository. If you are running
     * this mojo from the command-line, you may want to disable this. By default, artifacts will be re-resolved.
     */
    @Parameter(property = "reResolve", defaultValue = "true")
    private boolean reResolve;

    /**
     * Determines how liberally the plugin will delete an artifact from the local repository. Values are: <br/>
     * <ul>
     * <li><b>file</b> - Eliminate only the artifact's file.</li>
     * <li><b>version</b> <i>(default)</i> - Eliminate all files associated with the version of the artifact.</li>
     * <li><b>artifactId</b> - Eliminate all files associated with the artifact's artifactId.</li>
     * <li><b>groupId</b> - Eliminate all files associated with the artifact's groupId.</li>
     * </ul>
     */
    @Parameter(property = "resolutionFuzziness", defaultValue = "version")
    private String resolutionFuzziness;

    /**
     * Whether this mojo should act on all transitive dependencies. Default value is true.
     */
    @Parameter(property = "actTransitively", defaultValue = "true")
    private boolean actTransitively;

    /**
     * Whether this plugin should output verbose messages. Default is false.
     */
    @Parameter(property = "verbose", defaultValue = "false")
    private boolean verbose;

    /**
     * Whether to purge only snapshot artifacts.
     *
     * @since 2.4
     */
    @Parameter(property = "snapshotsOnly", defaultValue = "false")
    private boolean snapshotsOnly;

    /**
     * Skip plugin execution completely. On the command line, use <code>-Dskip</code> or, since 3.12.0,
     * <code>-Dmdep.skip</code>; <code>-Dskip</code> wins if both are set.
     *
     * @since 2.7
     */
    @Parameter(property = "skip", defaultValue = "${mdep.skip}")
    private boolean skip;

    @Inject
    public PurgeLocalRepositoryMojo(MavenProject project, MavenSession session, ResolverUtil resolverUtil) {
        this.session = session;
        this.project = project;
        this.resolverUtil = resolverUtil;
    }

    /**
     * Includes only direct project dependencies.
     */
    private class DirectDependencyFilter extends AbstractFilter {
        private final Artifact projectArtifact;

        private final List<Dependency> directDependencies;

        /**
         * Default constructor.
         *
         * @param directDependencies set of dependencies objects which represent the direct dependencies of the project
         */
        DirectDependencyFilter(Artifact projectArtifact, List<Dependency> directDependencies) {
            this.projectArtifact = projectArtifact;
            this.directDependencies = directDependencies;
        }

        @Override
        public boolean accept(Node node, List<Node> parents) {

            if (artifactsGAMatch(node, projectArtifact.getGroupId(), projectArtifact.getArtifactId())) {
                return true;
            }
            for (Dependency dep : directDependencies) {
                if (this.artifactsGAMatch(node, dep.getGroupId(), dep.getArtifactId())) {
                    return true;
                }
            }
            return false;
        }

        /*
         * Compare the groupId:artifactId of two artifacts.
         */
        private boolean artifactsGAMatch(Node node, String groupId, String artifactId) {
            if (node.getDependency() == null) {
                return false;
            }

            if (!node.getDependency().getGroupId().equals(groupId)) {
                getLog().debug("Different groupId: " + node.getDependency() + "  " + groupId);
                return false;
            }
            if (!node.getDependency().getArtifactId().equals(artifactId)) {
                getLog().debug("Different artifactId: " + node.getDependency() + "  " + artifactId);
                return false;
            }
            return true;
        }
    }

    /**
     * Applies an include or exclude pattern filter to an artifact's type as well as to its file extension. The
     * pattern filters of the Resolver match the third element of {@code groupId:artifactId:extension:version} against
     * the file extension only, so a pattern naming a type such as {@code test-jar} would never match.
     */
    private class TypeOrExtensionFilter extends AbstractFilter {
        private final DependencyFilter patternFilter;

        private final boolean exclusion;

        /**
         * @param patternFilter a {@link PatternInclusionsFilter} or {@link PatternExclusionsFilter}
         * @param exclusion whether the pattern filter is an exclusion, which accepts the artifacts that match none
         */
        TypeOrExtensionFilter(TransformableFilter patternFilter, boolean exclusion) {
            this.patternFilter = patternFilter.transform(new EclipseAetherFilterTransformer());
            this.exclusion = exclusion;
        }

        @Override
        public boolean accept(Node node, List<Node> parents) {
            Dependency dependency = node.getDependency();
            if (dependency == null) {
                return false;
            }

            // a node without a type property falls back to the default type and extension
            String type = dependency.getType() != null ? dependency.getType() : "jar";
            ArtifactType artifactType =
                    session.getRepositorySession().getArtifactTypeRegistry().get(type);
            String extension = artifactType != null ? artifactType.getExtension() : type;

            Set<String> candidates = new LinkedHashSet<>(Arrays.asList(type, extension));
            for (String candidate : candidates) {
                org.eclipse.aether.artifact.Artifact artifact = new DefaultArtifact(
                        dependency.getGroupId(),
                        dependency.getArtifactId(),
                        dependency.getClassifier(),
                        candidate,
                        dependency.getVersion());
                DependencyNode candidateNode = new DefaultDependencyNode(
                        new org.eclipse.aether.graph.Dependency(artifact, dependency.getScope()));
                // an include is satisfied by one match, an exclude only by the absence of any match
                if (patternFilter.accept(candidateNode, Collections.emptyList()) != exclusion) {
                    return !exclusion;
                }
            }
            return exclusion;
        }
    }

    /**
     * Includes only snapshot artifacts.
     */
    private static class SnapshotsFilter extends AbstractFilter {
        @Override
        public boolean accept(Node node, List<Node> parents) {
            if (node.getDependency() == null) {
                return false;
            } else {
                return ArtifactUtils.isSnapshot(node.getDependency().getVersion());
            }
        }
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (isSkip()) {
            getLog().info("Skipping plugin execution");
            return;
        }

        if (!(manualInclude == null || manualInclude.isEmpty())) {
            manualIncludes = this.parseIncludes(manualInclude);
        }
        // If it's a manual purge, the only step is to delete from the local repo
        if (manualIncludes != null && !manualIncludes.isEmpty()) {
            manualPurge(manualIncludes);
            return;
        }

        Set<Artifact> purgedArtifacts = new HashSet<>();
        if (shouldPurgeAllProjectsInReactor()) {
            for (MavenProject reactorProject : reactorProjects) {
                purgeLocalRepository(reactorProject, purgedArtifacts);
            }
        } else {
            purgeLocalRepository(project, purgedArtifacts);
        }
    }

    /**
     * Determines if all projects in the reactor should be purged from their dependencies. When this goal is started on
     * the command-line, it is always the case. When it is bound to a phase in the lifecycle, it is never the case.
     *
     * @return <code>true</code> if all projects in the reactor should be purged, <code>false</code> otherwise
     */
    private boolean shouldPurgeAllProjectsInReactor() {
        Source source = mojoExecution.getSource();
        return reactorProjects.size() > 1 && source == Source.CLI;
    }

    /**
     * Purges the local repository for the dependencies in the given Maven project.
     *
     * @param theProject maven project
     * @param purgedArtifacts the artifacts that were already purged
     * @throws MojoFailureException in case of errors during the purge
     */
    private void purgeLocalRepository(MavenProject theProject, Set<Artifact> purgedArtifacts)
            throws MojoFailureException {
        List<Dependency> dependencies = theProject.getDependencies();

        TransformableFilter dependencyFilter = createPurgeArtifactsFilter(theProject, dependencies, purgedArtifacts);

        Set<Artifact> resolvedArtifactsToPurge =
                getFilteredResolvedArtifacts(theProject, dependencies, dependencyFilter);

        if (resolvedArtifactsToPurge.isEmpty()) {
            getLog().info("No artifacts included for purge for project: " + getProjectKey(theProject));
            return;
        }

        purgeArtifacts(theProject, resolvedArtifactsToPurge);
        purgedArtifacts.addAll(resolvedArtifactsToPurge);

        if (reResolve) {
            getLog().info("Re-resolving dependencies");
            try {
                reResolveArtifacts(theProject, resolvedArtifactsToPurge);
            } catch (ArtifactResolutionException e) {
                String failureMessage = "Failed to refresh project dependencies for: " + theProject.getId();
                throw new MojoFailureException(failureMessage, e);
            }
        }
    }

    /**
     * Purge/Delete artifacts from the local repository according to the given patterns.
     *
     * @param theIncludes the includes
     * @throws MojoExecutionException in case of an error
     */
    private void manualPurge(List<String> theIncludes) throws MojoExecutionException {
        MessageBuilder messageBuilder = MessageUtils.buffer();

        getLog().info(messageBuilder
                .a("Deleting ")
                .strong(theIncludes.size())
                .a(" manual ")
                .a(theIncludes.size() != 1 ? "dependencies" : "dependency")
                .a(" from ")
                .strong(localRepositoryBasedir())
                .build());

        for (String gavPattern : theIncludes) {
            if (gavPattern == null || gavPattern.isEmpty()) {
                getLog().debug("Skipping empty gav pattern");
                continue;
            }

            String relativePath = gavToPath(gavPattern);
            if (relativePath == null || relativePath.isEmpty()) {
                getLog().debug("Skipping empty relative path for gav pattern: " + gavPattern);
                continue;
            }

            String[] gav = gavPattern.split(":");
            for (File root : localRepositoryRoots(project, gav[0], gav.length > 1 ? gav[1] : "x")) {
                File purgeDir = new File(root, relativePath);
                if (purgeDir.exists()) {
                    getLog().debug("Deleting directory: " + purgeDir);
                    try {
                        PurgeLocalRepositoryMojo.deleteDirectory(purgeDir.toPath());
                    } catch (IOException e) {
                        throw new MojoExecutionException("Unable to purge directory: " + purgeDir);
                    }
                } else {
                    getLog().debug("Directory: " + purgeDir + " doesn't exist");
                }
            }
        }
    }

    /**
     * Returns the directories the local repository lays artifacts out under: its base directory and, for a split
     * local repository, the prefixed directories that hold installed and cached artifacts.
     *
     * @param theProject the project whose remote repositories may have cached the artifact
     * @param groupId the groupId of the artifact
     * @param artifactId the artifactId of the artifact
     * @return the base directory followed by any prefixed directories
     */
    private Set<File> localRepositoryRoots(MavenProject theProject, String groupId, String artifactId) {
        LocalRepositoryManager localRepositoryManager =
                session.getRepositorySession().getLocalRepositoryManager();
        File basedir = localRepositoryBasedir();
        if (localRepositoryManager == null) {
            return Collections.singleton(basedir);
        }
        Set<File> roots = new LinkedHashSet<>();
        roots.add(basedir);
        // A split prefix depends only on installed or cached, the remote repository, and release or snapshot.
        for (String version : Arrays.asList("0", "0-SNAPSHOT")) {
            DefaultArtifact probe = new DefaultArtifact(groupId, artifactId, "pom", version);
            String layoutPath = layoutPath(probe);
            List<String> paths = new ArrayList<>();
            paths.add(localRepositoryManager.getPathForLocalArtifact(probe));
            for (RemoteRepository repository : theProject.getRemoteProjectRepositories()) {
                paths.add(localRepositoryManager.getPathForRemoteArtifact(probe, repository, ""));
            }
            for (String path : paths) {
                if (path != null && path.endsWith(layoutPath)) {
                    roots.add(new File(basedir, path.substring(0, path.length() - layoutPath.length())));
                }
            }
        }
        return roots;
    }

    private File localRepositoryBasedir() {
        return session.getRepositorySession().getLocalRepository().getBasedir();
    }

    /**
     * Returns the path of an artifact in the default repository layout, without the prefixes that a
     * {@link LocalRepositoryManager} adds for a split local repository.
     */
    private static String layoutPath(org.eclipse.aether.artifact.Artifact artifact) {
        StringBuilder path = new StringBuilder(artifact.getGroupId().replace('.', '/'));
        path.append('/').append(artifact.getArtifactId());
        path.append('/').append(artifact.getBaseVersion());
        path.append('/').append(artifact.getArtifactId()).append('-').append(artifact.getVersion());
        if (!artifact.getClassifier().isEmpty()) {
            path.append('-').append(artifact.getClassifier());
        }
        if (!artifact.getExtension().isEmpty()) {
            path.append('.').append(artifact.getExtension());
        }
        return path.toString();
    }

    /**
     * Convert a groupId:artifactId:version to a file system path.
     *
     * @param gav the groupId:artifactId:version string
     * @return the corresponding path
     */
    private String gavToPath(String gav) {
        if (gav == null || gav.isEmpty()) {
            return null;
        }

        String[] pathComponents = gav.split(":");

        StringBuilder path = new StringBuilder(pathComponents[0].replace('.', '/'));

        for (int i = 1; i < pathComponents.length; ++i) {
            path.append("/").append(pathComponents[i]);
        }

        return path.toString();
    }

    /**
     * Create the includes exclude filter to use when resolving and purging dependencies Also excludes any "system"
     * scope dependencies.
     *
     * @param theProject the Maven project
     * @param dependencies the dependencies to use as a reference if we're excluding transitive dependencies
     * @param purgedArtifacts the artifacts already purged
     * @return the created filter
     */
    private TransformableFilter createPurgeArtifactsFilter(
            MavenProject theProject, List<Dependency> dependencies, Set<Artifact> purgedArtifacts) {
        List<TransformableFilter> subFilters = new ArrayList<>();

        // System dependencies should never be purged
        subFilters.add(ScopeFilter.excluding(Artifact.SCOPE_SYSTEM));

        if (this.snapshotsOnly) {
            subFilters.add(new SnapshotsFilter());
        }

        // The CLI includes/excludes overrides configuration in the pom
        if (!(this.include == null || this.include.isEmpty())) {
            this.includes = parseIncludes(this.include);
        }
        if (this.includes != null) {
            subFilters.add(new TypeOrExtensionFilter(new PatternInclusionsFilter(includes), false));
        }

        if (!(this.exclude == null || this.exclude.isEmpty())) {
            this.excludes = parseIncludes(this.exclude);
        }
        if (this.excludes != null) {
            subFilters.add(new TypeOrExtensionFilter(new PatternExclusionsFilter(excludes), true));
        }

        if (!actTransitively) {
            subFilters.add(new DirectDependencyFilter(theProject.getArtifact(), dependencies));
        }

        List<String> exclusions = new ArrayList<>(reactorProjects.size());
        // It doesn't make sense to include projects from the reactor here since they're likely not able to be resolved
        for (MavenProject reactorProject : reactorProjects) {
            exclusions.add(toPatternExcludes(reactorProject.getArtifact()));
        }
        // There is no need to consider a second time artifacts that were already purged (re-resolved or not)
        for (Artifact purgedArtifact : purgedArtifacts) {
            exclusions.add(toPatternExcludes(purgedArtifact));
        }
        subFilters.add(new PatternExclusionsFilter(exclusions));

        return new AndFilter(subFilters);
    }

    /**
     * Returns a string that represents a pattern for an exclude filter for the given artifact.
     *
     * @param artifact artifact
     * @return string representation of a pattern for an exclude filter for the given artifact
     */
    private String toPatternExcludes(Artifact artifact) {
        return artifact.getGroupId() + ":" + artifact.getArtifactId() + ":"
                + artifact.getArtifactHandler().getExtension() + ":" + artifact.getVersion();
    }

    /**
     * Convert comma separated list of includes to List object.
     *
     * @param theInclude the list of includes
     * @return the includes list
     */
    private List<String> parseIncludes(String theInclude) {
        List<String> theIncludes = new ArrayList<>();

        if (theInclude != null) {
            String[] elements = theInclude.split(",");
            theIncludes.addAll(Arrays.asList(elements));
        }

        return theIncludes;
    }

    private Set<Artifact> getFilteredResolvedArtifacts(
            MavenProject theProject, List<Dependency> dependencies, TransformableFilter filter) {
        ArtifactTypeRegistry artifactTypeRegistry =
                session.getRepositorySession().getArtifactTypeRegistry();
        List<org.eclipse.aether.graph.Dependency> resolverDependencies = dependencies.stream()
                .map(dependency -> RepositoryUtils.toDependency(dependency, artifactTypeRegistry))
                .collect(Collectors.toList());
        List<org.eclipse.aether.graph.Dependency> managedDependencies = theProject.getDependencyManagement() == null
                ? null
                : theProject.getDependencyManagement().getDependencies().stream()
                        .map(dependency -> RepositoryUtils.toDependency(dependency, artifactTypeRegistry))
                        .collect(Collectors.toList());
        DependencyFilter dependencyFilter = filter.transform(new EclipseAetherFilterTransformer());

        try {
            return resolverUtil
                    .resolveDependenciesForArtifact(
                            RepositoryUtils.toArtifact(theProject.getArtifact()),
                            resolverDependencies,
                            managedDependencies,
                            theProject.getRemoteProjectRepositories(),
                            dependencyFilter)
                    .stream()
                    .map(RepositoryUtils::toArtifact)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        } catch (DependencyResolutionException e) {
            getLog().debug("Unable to resolve all dependencies for: " + getProjectKey(theProject), e);
            getLog().info("Unable to resolve all dependencies for: " + getProjectKey(theProject)
                    + ". Falling back to non-transitive mode for initial artifact resolution.");
        }

        Set<Artifact> resolvedArtifacts = new LinkedHashSet<>();

        ArtifactFilter artifactFilter = filter.transform(new ArtifactIncludeFilterTransformer());

        for (org.eclipse.aether.graph.Dependency dependency : resolverDependencies) {
            org.eclipse.aether.artifact.Artifact coordinate = dependency.getArtifact();
            try {
                Artifact artifact = RepositoryUtils.toArtifact(
                        resolverUtil.resolveArtifact(coordinate, theProject.getRemoteProjectRepositories()));
                if (artifactFilter.include(artifact)) {
                    resolvedArtifacts.add(artifact);
                }
            } catch (org.eclipse.aether.resolution.ArtifactResolutionException | ArtifactDescriptorException e) {
                getLog().debug("Unable to resolve artifact: " + coordinate, e);
            }
        }
        return resolvedArtifacts;
    }

    private void purgeArtifacts(MavenProject theProject, Set<Artifact> artifacts) {
        MessageBuilder messageBuilder = MessageUtils.buffer();

        getLog().info(messageBuilder
                .a("Deleting ")
                .strong(artifacts.size())
                .a(" ")
                .strong(actTransitively ? "transitive" : "direct")
                .a(artifacts.size() != 1 ? " dependencies" : " dependency")
                .a(" for project ")
                .strong(getProjectKey(theProject))
                .a(" from ")
                .strong(localRepositoryBasedir())
                .a(" with artifact ")
                .strong(resolutionFuzziness)
                .a(" resolution fuzziness")
                .build());

        for (Artifact artifact : artifacts) {
            verbose("Purging artifact: " + artifact.getId());

            for (File deleteTarget : findDeleteTargets(theProject, artifact)) {
                verbose("Deleting: " + deleteTarget);

                if (deleteTarget.isDirectory()) {
                    try {
                        PurgeLocalRepositoryMojo.deleteDirectory(deleteTarget.toPath());
                    } catch (IOException e) {
                        getLog().warn("Unable to purge local repository location: " + deleteTarget, e);
                    }
                } else {
                    if (!deleteTarget.delete()) {
                        deleteTarget.deleteOnExit();
                        getLog().warn("Unable to purge local repository location immediately: " + deleteTarget);
                    }
                }
            }
            artifact.setResolved(false);
        }
    }

    private void reResolveArtifacts(MavenProject theProject, Set<Artifact> artifacts)
            throws ArtifactResolutionException {
        List<Artifact> missingArtifacts = new ArrayList<>();

        for (Artifact artifact : artifacts) {
            verbose("Resolving artifact: " + artifact.getId());
            try {
                resolverUtil.resolveArtifact(
                        RepositoryUtils.toArtifact(artifact), theProject.getRemoteProjectRepositories());
            } catch (org.eclipse.aether.resolution.ArtifactResolutionException | ArtifactDescriptorException e) {
                verbose(e.getMessage());
                missingArtifacts.add(artifact);
            }
        }

        if (!missingArtifacts.isEmpty()) {
            StringBuilder message = new StringBuilder("required artifacts missing:");
            message.append(System.lineSeparator());
            for (Artifact missingArtifact : missingArtifacts) {
                message.append("  ").append(missingArtifact.getId()).append(System.lineSeparator());
            }
            message.append(System.lineSeparator());
            message.append("for the artifact:");

            throw new ArtifactResolutionException(
                    message.toString(), theProject.getArtifact(), theProject.getRemoteArtifactRepositories());
        }
    }

    private List<File> findDeleteTargets(MavenProject theProject, Artifact artifact) {
        List<File> deleteTargets = new ArrayList<>();
        for (File root : localRepositoryRoots(theProject, artifact.getGroupId(), artifact.getArtifactId())) {
            // Use the layout path in case artifact.getFile() is not set
            File deleteTarget = new File(root, layoutPath(RepositoryUtils.toArtifact(artifact)));
            for (File target : findDeleteTargets(deleteTarget)) {
                if (target.exists()) {
                    deleteTargets.add(target);
                }
            }
        }
        return deleteTargets;
    }

    private List<File> findDeleteTargets(File deleteTarget) {
        if (GROUP_ID_FUZZINESS.equals(resolutionFuzziness)) {
            // get the groupId dir.
            deleteTarget = deleteTarget.getParentFile().getParentFile().getParentFile();
        } else if (ARTIFACT_ID_FUZZINESS.equals(resolutionFuzziness)) {
            // get the artifactId dir.
            deleteTarget = deleteTarget.getParentFile().getParentFile();
        } else if (VERSION_FUZZINESS.equals(resolutionFuzziness)) {
            // get the version dir.
            deleteTarget = deleteTarget.getParentFile();
        } else {
            // it's file fuzziness.
            return Collections.singletonList(deleteTarget);
        }

        if (snapshotsOnly && !VERSION_FUZZINESS.equals(resolutionFuzziness)) {
            // The groupId or artifactId directory also holds release versions, which must be kept.
            List<File> snapshotDirectories = new ArrayList<>();
            collectSnapshotVersionDirectories(deleteTarget, snapshotDirectories);
            return snapshotDirectories;
        }
        return Collections.singletonList(deleteTarget);
    }

    /**
     * Collects, below the given directory, the version directories of snapshots, without descending into them.
     */
    private void collectSnapshotVersionDirectories(File directory, List<File> snapshotDirectories) {
        File[] children = directory.listFiles(File::isDirectory);
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (ArtifactUtils.isSnapshot(child.getName())) {
                snapshotDirectories.add(child);
            } else {
                collectSnapshotVersionDirectories(child, snapshotDirectories);
            }
        }
    }

    private void verbose(String message) {
        if (verbose || getLog().isDebugEnabled()) {
            getLog().info(message);
        }
    }

    private String getProjectKey(MavenProject project) {
        return project.getArtifactId();
    }

    /**
     * @return {@link #skip}
     */
    public boolean isSkip() {
        return skip;
    }

    /**
     * @param skip {@link #skip}
     */
    public void setSkip(boolean skip) {
        this.skip = skip;
    }

    static void deleteDirectory(final Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        final IOException[] failure = new IOException[1];
        Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                try {
                    Files.delete(file);
                } catch (IOException e) {
                    failure[0] = e;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                failure[0] = exc;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                if (exc != null) {
                    failure[0] = exc;
                }
                try {
                    Files.delete(dir);
                } catch (IOException e) {
                    failure[0] = e;
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
    }
}
