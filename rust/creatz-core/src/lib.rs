//! Platform-independent domain core for CREATZ NEXT.
//! Android UI and Media3 remain platform adapters while logic migrates here.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReleaseKind { Album, Ep, Single, Mixtape }

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReleaseStage { Concept, Writing, Recording, Mixing, Mastering, Completed }

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TrackStage { Idea, Writing, Recording, Mixing, Mastered }

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DemoVersion {
    pub id: String,
    pub title: String,
    pub audio_reference: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Track {
    pub id: String,
    pub title: String,
    pub demos: Vec<DemoVersion>,
    pub stage: TrackStage,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Release {
    pub id: String,
    pub title: String,
    pub tracks: Vec<Track>,
    pub stage: ReleaseStage,
}

/// Validate project structure. Returns stable, user-readable error messages.
pub fn validate_release(release: &Release) -> Vec<String> {
    let mut errors = Vec::new();
    if release.id.trim().is_empty() { errors.push("Release ID must not be blank.".into()); }
    if release.title.trim().is_empty() { errors.push("Release title must not be blank.".into()); }

    for (index, track) in release.tracks.iter().enumerate() {
        let label = if track.title.trim().is_empty() { format!("Track {}", index + 1) } else { track.title.clone() };
        if track.id.trim().is_empty() { errors.push("Track IDs must not be blank.".into()); }
        if track.title.trim().is_empty() { errors.push(format!("{label} must have a title.")); }
        for demo in &track.demos {
            if demo.id.trim().is_empty() { errors.push(format!("{label} has a demo with a blank ID.")); }
            if demo.title.trim().is_empty() { errors.push(format!("{label} has a demo with a blank title.")); }
            if demo.audio_reference.trim().is_empty() {
                let demo_label = if demo.title.trim().is_empty() { "Untitled demo" } else { &demo.title };
                errors.push(format!("{label} / {demo_label} has no audio reference."));
            }
        }
    }

    let mut track_ids = std::collections::HashSet::new();
    for track in &release.tracks {
        if !track_ids.insert(&track.id) {
            errors.push("Track IDs must be unique.".into());
            break;
        }
    }
    for track in &release.tracks {
        let mut demo_ids = std::collections::HashSet::new();
        if track.demos.iter().any(|demo| !demo_ids.insert(&demo.id)) {
            errors.push(format!("{} has duplicate demo IDs.", if track.title.trim().is_empty() { "Track" } else { &track.title }));
        }
    }
    errors
}

#[cfg(test)]
mod tests {
    use super::*;

    fn valid_release() -> Release {
        Release { id: "release-1".into(), title: "First EP".into(), tracks: vec![Track {
            id: "track-1".into(), title: "Intro".into(), stage: TrackStage::Idea,
            demos: vec![DemoVersion { id: "demo-1".into(), title: "v1".into(), audio_reference: "content://audio/1".into() }],
        }], stage: ReleaseStage::Concept }
    }

    #[test]
    fn accepts_valid_project() { assert!(validate_release(&valid_release()).is_empty()); }

    #[test]
    fn rejects_blank_release_and_track_fields() {
        let mut release = valid_release();
        release.id.clear(); release.title.clear(); release.tracks[0].title.clear();
        let errors = validate_release(&release);
        assert!(errors.iter().any(|e| e == "Release ID must not be blank."));
        assert!(errors.iter().any(|e| e == "Release title must not be blank."));
        assert!(errors.iter().any(|e| e == "Track 1 must have a title."));
    }

    #[test]
    fn rejects_duplicate_track_and_demo_ids() {
        let mut release = valid_release();
        let duplicate_demo = release.tracks[0].demos[0].clone();
        release.tracks[0].demos.push(duplicate_demo);
        let duplicate_track = release.tracks[0].clone();
        release.tracks.push(duplicate_track);
        let errors = validate_release(&release);
        assert!(errors.iter().any(|e| e == "Track IDs must be unique."));
        assert!(errors.iter().any(|e| e == "Intro has duplicate demo IDs."));
    }

    #[test]
    fn rejects_demo_without_audio_reference() {
        let mut release = valid_release();
        release.tracks[0].demos[0].audio_reference.clear();
        assert!(validate_release(&release).iter().any(|e| e == "Intro / v1 has no audio reference."));
    }
}
