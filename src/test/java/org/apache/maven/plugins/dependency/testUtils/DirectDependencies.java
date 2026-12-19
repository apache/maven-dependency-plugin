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
package org.apache.maven.plugins.dependency.testUtils;

import java.util.Set;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.model.Dependency;
import org.apache.maven.project.MavenProject;

/**
 * Declares artifacts as direct dependencies of a test project.
 */
public final class DirectDependencies {

    private DirectDependencies() {}

    /**
     * Adds a declared dependency to the project for each of the given artifacts.
     *
     * @param project the project
     * @param artifacts the artifacts that are direct dependencies of the project
     */
    public static void declare(MavenProject project, Set<Artifact> artifacts) {
        for (Artifact artifact : artifacts) {
            Dependency dependency = new Dependency();
            dependency.setGroupId(artifact.getGroupId());
            dependency.setArtifactId(artifact.getArtifactId());
            dependency.setVersion(artifact.getVersion());
            dependency.setType(artifact.getType());
            dependency.setClassifier(artifact.getClassifier());
            dependency.setScope(artifact.getScope());
            project.getDependencies().add(dependency);
        }
    }
}
