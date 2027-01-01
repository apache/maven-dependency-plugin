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
package org.apache.maven.plugins.dependency.tree;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugins.dependency.tree.DependencyNode.VerboseInfo;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.CollectResult;
import org.eclipse.aether.graph.DefaultDependencyNode;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.util.artifact.DefaultArtifactTypeRegistry;
import org.eclipse.aether.util.graph.manager.DependencyManagerUtils;
import org.eclipse.aether.util.graph.transformer.ConflictResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DependencyTreeBuilderTest {

    @ParameterizedTest
    @CsvSource({
        "1.0, 1.0, duplicate, 1.0",
        "1.0, 2.0, conflict, 2.0",
        "1.0-20261114.120000-1, 1.0-20261114.120000-1, duplicate, 1.0-SNAPSHOT",
        "1.0-SNAPSHOT, 1.0-20261114.120000-1, conflict, 1.0-SNAPSHOT",
        "1.0-20261114.120000-1, 1.0-20261115.080000-2, conflict, 1.0-SNAPSHOT"
    })
    void omittedNodeIsADuplicateOnlyOfTheSameFullVersion(
            String loserVersion, String winnerVersion, String omittedReason, String shownWinnerVersion) {
        DefaultDependencyNode winner = node(winnerVersion);
        DefaultDependencyNode loser = node(loserVersion);
        loser.setData(ConflictResolver.NODE_DATA_WINNER, winner);
        Artifact artifact = RepositoryUtils.toArtifact(loser.getArtifact());

        VerboseInfo info = DependencyTreeBuilder.verboseInfo(loser, artifact);

        assertEquals(omittedReason, info.getOmittedReason());
        assertEquals(shownWinnerVersion, info.getWinnerVersion());
    }

    @Test
    void verboseNodesMarkOptionalDependencies() throws Exception {
        DefaultDependencyNode root = new DefaultDependencyNode(new DefaultArtifact("g:project:1.0"));
        DefaultDependencyNode included = node("1.0");
        included.setOptional(true);
        DefaultDependencyNode managed = node("1.0");
        managed.setOptional(true);
        managed.setManagedBits(org.eclipse.aether.graph.DependencyNode.MANAGED_VERSION);
        managed.setData(DependencyManagerUtils.NODE_DATA_PREMANAGED_VERSION, "0.9");
        DefaultDependencyNode omitted = node("1.0");
        omitted.setOptional(true);
        omitted.setData(ConflictResolver.NODE_DATA_WINNER, included);
        root.setChildren(Arrays.asList(included, managed, omitted));
        RepositorySystem repositorySystem = mock(RepositorySystem.class);
        when(repositorySystem.collectDependencies(any(), any()))
                .thenReturn(new CollectResult(new CollectRequest()).setRoot(root));
        MavenProject project = new MavenProject();
        project.setArtifact(RepositoryUtils.toArtifact(root.getArtifact()));
        DefaultRepositorySystemSession session = new DefaultRepositorySystemSession();
        session.setArtifactTypeRegistry(new DefaultArtifactTypeRegistry());

        DependencyNode tree = new DependencyTreeBuilder(repositorySystem, null).buildVerbose(project, session, null);

        assertEquals(
                Arrays.asList(
                        "g:a:jar:1.0:compile (optional)",
                        "g:a:jar:1.0:compile (optional) (version managed from 0.9)",
                        "(g:a:jar:1.0:compile (optional) - omitted for duplicate)"),
                tree.getChildren().stream().map(DependencyNode::toNodeString).collect(Collectors.toList()));
    }

    private static DefaultDependencyNode node(String version) {
        return new DefaultDependencyNode(new Dependency(new DefaultArtifact("g:a:" + version), "compile"));
    }
}
