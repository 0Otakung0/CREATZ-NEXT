//! Platform-independent CREATZ NEXT domain and legacy project storage.
use serde::{Deserialize,Serialize};
use std::collections::HashSet;
use std::fs::{self, OpenOptions};
use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};

const MAX_PROJECT_FILE_BYTES: u64 = 4 * 1024 * 1024;
static PROJECT_TEMP_COUNTER: AtomicU64 = AtomicU64::new(0);
#[derive(Debug,Clone,Copy,PartialEq,Eq)] pub enum ReleaseKind{Album,Ep,Single,Mixtape}
#[derive(Debug,Clone,Copy,PartialEq,Eq)] pub enum ReleaseStage{Concept,Writing,Recording,Mixing,Mastering,Completed}
#[derive(Debug,Clone,Copy,PartialEq,Eq)] pub enum TrackStage{Idea,Writing,Recording,Mixing,Mastered}
fn d_kind()->String{"Album".into()} fn d_release()->String{"Concept".into()} fn d_track()->String{"Idea".into()} fn d_lyrics()->String{"Plain Text".into()}
#[derive(Debug,Clone,Default,PartialEq,Eq,Serialize,Deserialize)]
pub struct DemoVersion{
 #[serde(default)] pub id:String,
 #[serde(rename="name",alias="title",default)] pub title:String,
 #[serde(rename="uri",alias="audioReference",default)] pub audio_reference:String,
 #[serde(default)] pub note:String,
 #[serde(rename="createdAt",alias="createdAtEpochMillis",default)] pub created_at_epoch_millis:i64,
 #[serde(default)] pub favorite:bool,
 #[serde(rename="backupPath",default)] pub backup_path:String,
}
#[derive(Debug,Clone,Default,PartialEq,Eq,Serialize,Deserialize)]
pub struct Track{
 #[serde(default)] pub id:String,
 #[serde(rename="name",alias="title",default)] pub title:String,
 #[serde(default)] pub demos:Vec<DemoVersion>,
 #[serde(default)] pub genre:String, #[serde(default)] pub bpm:String,
 #[serde(rename="musicalKey",default)] pub musical_key:String,
 #[serde(default)] pub lyrics:String,
 #[serde(rename="lyricsFormat",default="d_lyrics")] pub lyrics_format:String,
 #[serde(rename="lyricsFileName",default)] pub lyrics_file_name:String,
 #[serde(rename="productionNotes",default)] pub production_notes:String,
 #[serde(default="d_track")] pub status:String,
 #[serde(default,skip_serializing)] pub audio:Option<String>,
}
#[derive(Debug,Clone,PartialEq,Eq,Serialize,Deserialize)]
pub struct Release{
 #[serde(default)] pub id:String,
 #[serde(rename="name",alias="title",default)] pub title:String,
 #[serde(default="d_kind")] pub kind:String,
 #[serde(default)] pub genre:String, #[serde(default)] pub concept:String,
 #[serde(rename="coverUri",default)] pub cover_uri:String,
 #[serde(rename="coverBackupPath",default)] pub cover_backup_path:String,
 #[serde(default)] pub moodboard:String,
 #[serde(rename="songs",alias="tracks",default)] pub tracks:Vec<Track>,
 #[serde(default="d_release")] pub stage:String,
 #[serde(rename="createdAt",default)] pub created_at_epoch_millis:i64,
}
pub fn import_projects_json(json:&str)->Result<Vec<Release>,String>{
 let mut ps:Vec<Release>=serde_json::from_str(json).map_err(|e|format!("Could not read CREATZ project data: {e}"))?;
 for (ri,p) in ps.iter_mut().enumerate(){if p.id.trim().is_empty(){p.id=format!("legacy-release-{}",ri+1);}
  for (ti,t) in p.tracks.iter_mut().enumerate(){if t.id.trim().is_empty(){t.id=format!("{}-track-{}",p.id,ti+1);}
   if t.demos.is_empty(){if let Some(uri)=t.audio.take().filter(|v|!v.trim().is_empty()){t.demos.push(DemoVersion{id:format!("{}-demo-1",t.id),title:"Original demo".into(),audio_reference:uri,note:String::new(),created_at_epoch_millis:0,favorite:false,backup_path:String::new()});}}
   for (di,d) in t.demos.iter_mut().enumerate(){if d.id.trim().is_empty(){d.id=format!("{}-demo-{}",t.id,di+1);}}
  }
 } Ok(ps)
}
pub fn export_projects_json(ps:&[Release])->Result<String,String>{serde_json::to_string(ps).map_err(|e|format!("Could not write CREATZ project data: {e}"))}

/// A parsed lyric line. LRC timestamps are represented in milliseconds.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LyricLine {
    #[serde(rename = "startMs")]
    pub start_ms: Option<i64>,
    pub text: String,
}

fn parse_lrc_timestamp(value: &[u8]) -> Option<i64> {
    let separator = value.iter().position(|byte| *byte == b':')?;
    let minutes = &value[..separator];
    if minutes.is_empty() || minutes.len() > 2 || !minutes.iter().all(u8::is_ascii_digit) {
        return None;
    }
    let rest = &value[separator + 1..];
    let fraction_separator = rest.iter().position(|byte| *byte == b'.' || *byte == b':');
    let seconds = fraction_separator.map_or(rest, |index| &rest[..index]);
    if seconds.len() != 2 || !seconds.iter().all(u8::is_ascii_digit) {
        return None;
    }
    let fraction = fraction_separator.map(|index| &rest[index + 1..]).unwrap_or(&[]);
    if fraction_separator.is_some() && fraction.is_empty() {
        return None;
    }
    if fraction.len() > 3 || !fraction.iter().all(u8::is_ascii_digit) {
        return None;
    }
    let minutes = std::str::from_utf8(minutes).ok()?.parse::<i64>().ok()?;
    let seconds = std::str::from_utf8(seconds).ok()?.parse::<i64>().ok()?;
    let fraction_value = if fraction.is_empty() {
        0
    } else {
        std::str::from_utf8(fraction).ok()?.parse::<i64>().ok()?
    };
    let millis = match fraction.len() {
        0 => 0,
        1 => fraction_value * 100,
        2 => fraction_value * 10,
        _ => fraction_value,
    };
    Some(minutes.saturating_mul(60_000)
        .saturating_add(seconds.saturating_mul(1_000))
        .saturating_add(millis))
}

/// Parse standard LRC lines, including multiple timestamps on one lyric line.
pub fn parse_lrc_lyrics(content: &str) -> Vec<LyricLine> {
    let mut parsed = Vec::new();
    for raw_line in content.lines() {
        let bytes = raw_line.as_bytes();
        let mut timestamps = Vec::new();
        let mut last_timestamp_close = None;
        let mut cursor = 0;
        while cursor < bytes.len() {
            if bytes[cursor] != b'[' {
                cursor += 1;
                continue;
            }
            let Some(relative_end) = bytes[cursor + 1..].iter().position(|byte| *byte == b']') else {
                cursor += 1;
                continue;
            };
            let close = cursor + 1 + relative_end;
            if let Some(start_ms) = parse_lrc_timestamp(&bytes[cursor + 1..close]) {
                timestamps.push(start_ms);
                last_timestamp_close = Some(close);
            }
            cursor = close + 1;
        }
        if let Some(last_close) = last_timestamp_close {
            let text = raw_line[last_close + 1..].trim().to_owned();
            for start_ms in timestamps {
                parsed.push(LyricLine { start_ms: Some(start_ms), text: text.clone() });
            }
        }
    }
    parsed.sort_by_key(|line| line.start_ms.unwrap_or(i64::MAX));
    parsed
}
pub fn validate_release(p:&Release)->Vec<String>{
 let mut e=Vec::new();
 if p.id.trim().is_empty(){e.push("Release ID must not be blank.".into());}
 if p.title.trim().is_empty(){e.push("Release title must not be blank.".into());}
 let mut track_ids=HashSet::new();
 for (i,t) in p.tracks.iter().enumerate(){
  let label=if t.title.trim().is_empty(){format!("Track {}",i+1)}else{t.title.clone()};
  if t.id.trim().is_empty(){e.push(format!("{label} has a blank ID."));}
  if t.title.trim().is_empty(){e.push(format!("{label} must have a title."));}
  if !track_ids.insert(&t.id){e.push("Track IDs must be unique.".into());}
  let mut demo_ids=HashSet::new();
  for d in &t.demos{
   if d.id.trim().is_empty(){e.push(format!("{label} has a demo with a blank ID."));}
   if d.title.trim().is_empty(){e.push(format!("{label} has a demo with a blank title."));}
   if !demo_ids.insert(&d.id){e.push(format!("{label} has duplicate demo IDs."));}
   // A demo without an audio URI is a valid draft; metadata can be saved before audio is attached.
  }
 }
 e
}

/// Validate an entire library, including ID uniqueness across releases, tracks, and demos.
pub fn validate_projects(projects:&[Release])->Vec<String>{
 let mut errors=Vec::new();
 let mut release_ids=HashSet::new();
 let mut track_ids=HashSet::new();
 let mut demo_ids=HashSet::new();
 for release in projects{
  errors.extend(validate_release(release));
  if !release.id.trim().is_empty() && !release_ids.insert(&release.id){
   errors.push("Release IDs must be unique.".into());
  }
  for track in &release.tracks{
   if !track.id.trim().is_empty() && !track_ids.insert(&track.id){
    errors.push("Track IDs must be unique across releases.".into());
   }
   for demo in &track.demos{
    if !demo.id.trim().is_empty() && !demo_ids.insert(&demo.id){
     errors.push("Demo IDs must be unique across the library.".into());
    }
   }
  }
 }
 errors
}
/// Insert a release into a library after checking its domain invariants.
pub fn add_release(projects:&mut Vec<Release>, release:Release)->Result<(),Vec<String>>{
 let mut candidate=projects.clone();
 candidate.push(release.clone());
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 projects.push(release);
 Ok(())
}

/// Replace an existing release by stable ID. The original library is unchanged on failure.
pub fn update_release(projects:&mut Vec<Release>, release:Release)->Result<(),Vec<String>>{
 let Some(index)=projects.iter().position(|item|item.id==release.id) else {
  return Err(vec!["Release to update was not found.".into()]);
 };
 let mut candidate=projects.clone();
 candidate[index]=release.clone();
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 projects[index]=release;
 Ok(())
}

/// Remove a release by stable ID. Returns false when no matching release exists.
pub fn remove_release(projects:&mut Vec<Release>, id:&str)->bool{
 if let Some(index)=projects.iter().position(|item|item.id==id){
  projects.remove(index);
  true
 }else{false}
}


/// Insert a track into a release, preserving library-wide stable-ID invariants.
pub fn add_track(projects:&mut Vec<Release>, release_id:&str, track:Track)->Result<(),Vec<String>>{
 let mut candidate=projects.clone();
 let Some(release)=candidate.iter_mut().find(|item|item.id==release_id) else {
  return Err(vec!["Release for track insertion was not found.".into()]);
 };
 release.tracks.push(track);
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 *projects=candidate;
 Ok(())
}
/// Replace a track selected by stable ID. Failed updates leave the library unchanged.
pub fn update_track(projects:&mut Vec<Release>, release_id:&str, track:Track)->Result<(),Vec<String>>{
 let mut candidate=projects.clone();
 let Some(release)=candidate.iter_mut().find(|item|item.id==release_id) else {
  return Err(vec!["Release for track update was not found.".into()]);
 };
 let Some(index)=release.tracks.iter().position(|item|item.id==track.id) else {
  return Err(vec!["Track to update was not found.".into()]);
 };
 release.tracks[index]=track;
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 *projects=candidate;
 Ok(())
}
/// Remove a track by stable ID.
pub fn remove_track(projects:&mut Vec<Release>, release_id:&str, track_id:&str)->bool{
 let Some(release)=projects.iter_mut().find(|item|item.id==release_id) else {return false;};
 if let Some(index)=release.tracks.iter().position(|item|item.id==track_id){release.tracks.remove(index);true}else{false}
}
/// Insert a demo version into a track after validating IDs across the whole library.
pub fn add_demo(projects:&mut Vec<Release>, release_id:&str, track_id:&str, demo:DemoVersion)->Result<(),Vec<String>>{
 let mut candidate=projects.clone();
 let Some(release)=candidate.iter_mut().find(|item|item.id==release_id) else {
  return Err(vec!["Release for demo insertion was not found.".into()]);
 };
 let Some(track)=release.tracks.iter_mut().find(|item|item.id==track_id) else {
  return Err(vec!["Track for demo insertion was not found.".into()]);
 };
 track.demos.push(demo);
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 *projects=candidate;
 Ok(())
}
/// Replace a demo selected by stable ID within its parent track.
pub fn update_demo(projects:&mut Vec<Release>, release_id:&str, track_id:&str, demo:DemoVersion)->Result<(),Vec<String>>{
 let mut candidate=projects.clone();
 let Some(release)=candidate.iter_mut().find(|item|item.id==release_id) else {
  return Err(vec!["Release for demo update was not found.".into()]);
 };
 let Some(track)=release.tracks.iter_mut().find(|item|item.id==track_id) else {
  return Err(vec!["Track for demo update was not found.".into()]);
 };
 let Some(index)=track.demos.iter().position(|item|item.id==demo.id) else {
  return Err(vec!["Demo to update was not found.".into()]);
 };
 track.demos[index]=demo;
 let errors=validate_projects(&candidate);
 if !errors.is_empty(){return Err(errors);}
 *projects=candidate;
 Ok(())
}
/// Remove a demo version by stable ID.
pub fn remove_demo(projects:&mut Vec<Release>, release_id:&str, track_id:&str, demo_id:&str)->bool{
 let Some(release)=projects.iter_mut().find(|item|item.id==release_id) else {return false;};
 let Some(track)=release.tracks.iter_mut().find(|item|item.id==track_id) else {return false;};
 if let Some(index)=track.demos.iter().position(|item|item.id==demo_id){track.demos.remove(index);true}else{false}
}


/// Apply one track/demo CRUD operation to a JSON library and return the updated JSON.
/// The operation is atomic: invalid entities or missing parents never modify the caller's data.
pub fn apply_track_demo_mutation(
    json: &str,
    operation: &str,
    release_id: &str,
    track_id: &str,
    entity_id: &str,
    entity_json: &str,
) -> Result<String, Vec<String>> {
    let mut projects = import_projects_json(json).map_err(|error| vec![error])?;
    let result = match operation {
        "add_release" => {
            let entity: Release = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read release data: {error}")])?;
            add_release(&mut projects, entity)
        }
        "update_release" => {
            let entity: Release = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read release data: {error}")])?;
            update_release(&mut projects, entity)
        }
        "remove_release" => {
            if remove_release(&mut projects, release_id) { Ok(()) }
            else { Err(vec!["Release to remove was not found.".into()]) }
        }
        "add_track" => {
            let entity: Track = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read track data: {error}")])?;
            add_track(&mut projects, release_id, entity)
        }
        "update_track" => {
            let entity: Track = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read track data: {error}")])?;
            update_track(&mut projects, release_id, entity)
        }
        "remove_track" => {
            if remove_track(&mut projects, release_id, track_id) { Ok(()) }
            else { Err(vec!["Track to remove was not found.".into()]) }
        }
        "add_demo" => {
            let entity: DemoVersion = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read demo data: {error}")])?;
            add_demo(&mut projects, release_id, track_id, entity)
        }
        "update_demo" => {
            let entity: DemoVersion = serde_json::from_str(entity_json)
                .map_err(|error| vec![format!("Could not read demo data: {error}")])?;
            update_demo(&mut projects, release_id, track_id, entity)
        }
        "remove_demo" => {
            if remove_demo(&mut projects, release_id, track_id, entity_id) { Ok(()) }
            else { Err(vec!["Demo to remove was not found.".into()]) }
        }
        _ => Err(vec!["Unsupported track/demo operation.".into()]),
    };
    result?;
    export_projects_json(&projects).map_err(|error| vec![error])
}



/// Load and normalize a project library from the app-private Rust-owned file.
/// Missing files are reported as Ok(None), while malformed or oversized files are errors.
pub fn load_projects_file(path: &Path) -> Result<Option<String>, String> {
    if !path.exists() {
        return Ok(None);
    }
    let metadata = fs::metadata(path)
        .map_err(|error| format!("Could not inspect project file: {error}"))?;
    if metadata.len() > MAX_PROJECT_FILE_BYTES {
        return Err("Project file exceeds the 4 MiB safety limit.".into());
    }
    let file = fs::File::open(path)
        .map_err(|error| format!("Could not open project file: {error}"))?;
    let mut raw = String::new();
    file.take(MAX_PROJECT_FILE_BYTES + 1)
        .read_to_string(&mut raw)
        .map_err(|error| format!("Could not read project file: {error}"))?;
    if raw.len() as u64 > MAX_PROJECT_FILE_BYTES {
        return Err("Project file exceeds the 4 MiB safety limit.".into());
    }
    let projects = import_projects_json(&raw)?;
    export_projects_json(&projects).map(Some)
}

/// Persist normalized project JSON using a same-directory temporary file and atomic rename.
/// The caller's existing file is left untouched when parsing or writing fails.
pub fn save_projects_file(path: &Path, json: &str) -> Result<String, String> {
    if json.len() as u64 > MAX_PROJECT_FILE_BYTES {
        return Err("Project data exceeds the 4 MiB safety limit.".into());
    }
    let projects = import_projects_json(json)?;
    let normalized = export_projects_json(&projects)?;
    if normalized.len() as u64 > MAX_PROJECT_FILE_BYTES {
        return Err("Normalized project data exceeds the 4 MiB safety limit.".into());
    }
    let parent = path.parent().ok_or_else(|| "Project file has no parent directory.".to_string())?;
    fs::create_dir_all(parent)
        .map_err(|error| format!("Could not create project storage directory: {error}"))?;
    let file_name = path.file_name().and_then(|name| name.to_str())
        .ok_or_else(|| "Project file name is invalid.".to_string())?;
    let counter = PROJECT_TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
    let temp_path = parent.join(format!(".{file_name}.{}.{}.tmp", std::process::id(), counter));

    let write_result = (|| -> Result<(), String> {
        let mut file = OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&temp_path)
            .map_err(|error| format!("Could not create temporary project file: {error}"))?;
        file.write_all(normalized.as_bytes())
            .map_err(|error| format!("Could not write project file: {error}"))?;
        file.sync_all()
            .map_err(|error| format!("Could not sync project file: {error}"))?;
        drop(file);
        fs::rename(&temp_path, path)
            .map_err(|error| format!("Could not atomically replace project file: {error}"))?;
        Ok(())
    })();

    if write_result.is_err() {
        let _ = fs::remove_file(&temp_path);
    }
    write_result?;
    Ok(normalized)
}

#[cfg(test)] mod tests{
 use super::*;
 const DATA:&str=r#"[{"name":"Night Drive","genre":"Alternative R&B","concept":"After dark","coverUri":"content://cover/7","coverBackupPath":"backup/cover.png","moodboard":"purple lights","kind":"Album","stage":"Mixing","songs":[{"name":"Midnight","genre":"R&B","bpm":"96","musicalKey":"E minor","lyrics":"verse one","lyricsFormat":"Plain Text","lyricsFileName":"midnight.txt","productionNotes":"soft synth bass","status":"Recording","demos":[{"name":"v2","uri":"content://audio/2","note":"new vocal","createdAt":42,"favorite":true,"backupPath":"backup/v2.wav"}]}]}]"#;
 #[test]fn release_crud_uses_stable_ids_and_preserves_library_on_error(){
  let mut projects=import_projects_json(DATA).unwrap();
  let original=projects[0].clone();
  let mut added=original.clone(); added.id="release-two".into(); added.title="Second".into();
  for (index,track) in added.tracks.iter_mut().enumerate(){track.id=format!("release-two-track-{}",index+1);for (demo_index,demo) in track.demos.iter_mut().enumerate(){demo.id=format!("release-two-track-{}-demo-{}",index+1,demo_index+1);}}
  assert!(add_release(&mut projects,added.clone()).is_ok());
  assert_eq!(projects.len(),2);
  let mut changed=added.clone(); changed.title="Updated".into();
  assert!(update_release(&mut projects,changed).is_ok());
  assert_eq!(projects[1].title,"Updated");
  let before=projects.clone();
  let mut invalid=projects[1].clone(); invalid.id=projects[0].id.clone();
  assert!(update_release(&mut projects,invalid).is_err());
  assert_eq!(projects,before);
  assert!(remove_release(&mut projects,"release-two"));
  assert_eq!(projects.len(),1);
  assert!(!remove_release(&mut projects,"missing"));
 }
 #[test]fn add_release_rejects_duplicate_ids_without_mutation(){
  let mut projects=import_projects_json(DATA).unwrap();
  let before=projects.clone();
  let duplicate=projects[0].clone();
  assert!(add_release(&mut projects,duplicate).is_err());
  assert_eq!(projects,before);
 }

 #[test]fn track_crud_uses_stable_ids_and_is_atomic(){
  let mut projects=import_projects_json(DATA).unwrap();
  let release_id=projects[0].id.clone();
  let mut track=Track{id:"new-track".into(),title:"New Track".into(),..Track::default()};
  assert!(add_track(&mut projects,&release_id,track.clone()).is_ok());
  assert_eq!(projects[0].tracks.len(),2);
  track.title="Renamed Track".into();
  assert!(update_track(&mut projects,&release_id,track.clone()).is_ok());
  assert_eq!(projects[0].tracks[1].title,"Renamed Track");
  let before=projects.clone();
  let duplicate=projects[0].tracks[0].clone();
  assert!(add_track(&mut projects,&release_id,duplicate).is_err());
  assert_eq!(projects,before);
  assert!(remove_track(&mut projects,&release_id,"new-track"));
  assert!(!remove_track(&mut projects,&release_id,"missing"));
 }
 #[test]fn demo_crud_uses_stable_ids_and_allows_metadata_only_drafts(){
  let mut projects=import_projects_json(DATA).unwrap();
  let release_id=projects[0].id.clone();
  let track_id=projects[0].tracks[0].id.clone();
  let demo=DemoVersion{id:"draft-demo".into(),title:"Verse idea".into(),..DemoVersion::default()};
  assert!(add_demo(&mut projects,&release_id,&track_id,demo.clone()).is_ok());
  assert_eq!(projects[0].tracks[0].demos.len(),2);
  let mut updated=demo.clone(); updated.title="Verse idea v2".into();
  assert!(update_demo(&mut projects,&release_id,&track_id,updated).is_ok());
  assert_eq!(projects[0].tracks[0].demos[1].title,"Verse idea v2");
  let before=projects.clone();
  let duplicate=projects[0].tracks[0].demos[0].clone();
  assert!(add_demo(&mut projects,&release_id,&track_id,duplicate).is_err());
  assert_eq!(projects,before);
  assert!(remove_demo(&mut projects,&release_id,&track_id,"draft-demo"));
  assert!(!remove_demo(&mut projects,&release_id,&track_id,"missing"));
 }

 #[test]fn json_release_mutations_round_trip_and_preserve_library(){
  let original_projects=import_projects_json(DATA).unwrap();
  let original=export_projects_json(&original_projects).unwrap();
  let mut added=original_projects[0].clone();
  added.id="json-release-two".into();
  added.title="Second release".into();
  for (index,track) in added.tracks.iter_mut().enumerate(){
   track.id=format!("json-release-two-track-{}",index+1);
   for (demo_index,demo) in track.demos.iter_mut().enumerate(){
    demo.id=format!("json-release-two-track-{}-demo-{}",index+1,demo_index+1);
   }
  }
  let added_json=serde_json::to_string(&added).unwrap();
  let with_added=apply_track_demo_mutation(&original,"add_release","","","",&added_json).unwrap();
  assert_eq!(import_projects_json(&with_added).unwrap().len(),2);
  let mut updated=added.clone();
  updated.title="Updated release".into();
  let updated_json=serde_json::to_string(&updated).unwrap();
  let with_updated=apply_track_demo_mutation(&with_added,"update_release","","","",&updated_json).unwrap();
  assert_eq!(import_projects_json(&with_updated).unwrap()[1].title,"Updated release");
  let removed=apply_track_demo_mutation(&with_updated,"remove_release","json-release-two","","","null").unwrap();
  assert_eq!(import_projects_json(&removed).unwrap().len(),1);
  assert!(apply_track_demo_mutation(&original,"remove_release","missing","","","null").is_err());
 }
 #[test]fn json_track_demo_mutations_are_atomic_and_round_trip(){
  let original=export_projects_json(&import_projects_json(DATA).unwrap()).unwrap();
  let projects=import_projects_json(&original).unwrap();
  let release_id=projects[0].id.clone();
  let track_id=projects[0].tracks[0].id.clone();
  let track=r#"{"id":"jni-track","name":"JNI Track"}"#;
  let with_track=apply_track_demo_mutation(&original,"add_track",&release_id,"","",track).unwrap();
  assert_eq!(import_projects_json(&with_track).unwrap()[0].tracks.len(),2);
  let renamed_track=r#"{"id":"jni-track","name":"JNI Track Updated"}"#;
  let with_updated_track=apply_track_demo_mutation(&with_track,"update_track",&release_id,"","",renamed_track).unwrap();
  assert_eq!(import_projects_json(&with_updated_track).unwrap()[0].tracks[1].title,"JNI Track Updated");
  let demo=r#"{"id":"jni-demo","name":"Metadata draft"}"#;
  let with_demo=apply_track_demo_mutation(&with_updated_track,"add_demo",&release_id,&track_id,"",demo).unwrap();
  assert_eq!(import_projects_json(&with_demo).unwrap()[0].tracks[0].demos.len(),2);
  let updated=r#"{"id":"jni-demo","name":"Updated metadata"}"#;
  let with_updated=apply_track_demo_mutation(&with_demo,"update_demo",&release_id,&track_id,"",updated).unwrap();
  assert_eq!(import_projects_json(&with_updated).unwrap()[0].tracks[0].demos[1].title,"Updated metadata");
  let removed=apply_track_demo_mutation(&with_updated,"remove_demo",&release_id,&track_id,"jni-demo","null").unwrap();
  assert_eq!(import_projects_json(&removed).unwrap()[0].tracks[0].demos.len(),1);
  let removed_track=apply_track_demo_mutation(&removed,"remove_track",&release_id,"jni-track","","null").unwrap();
  assert_eq!(import_projects_json(&removed_track).unwrap()[0].tracks.len(),1);
  assert!(apply_track_demo_mutation(&original,"unknown",&release_id,&track_id,"","null").is_err());
  assert!(apply_track_demo_mutation(&original,"add_track",&release_id,"","","not-json").is_err());
 }

 #[test]fn imports_all_legacy_metadata(){let p=import_projects_json(DATA).unwrap();let r=&p[0];let t=&r.tracks[0];let d=&t.demos[0];assert_eq!(r.id,"legacy-release-1");assert_eq!(r.cover_uri,"content://cover/7");assert_eq!(r.cover_backup_path,"backup/cover.png");assert_eq!(t.bpm,"96");assert_eq!(t.musical_key,"E minor");assert_eq!(t.lyrics,"verse one");assert_eq!(t.production_notes,"soft synth bass");assert_eq!(d.audio_reference,"content://audio/2");assert_eq!(d.backup_path,"backup/v2.wav");assert!(d.favorite);}
 #[test]fn imports_old_audio_field(){let p=import_projects_json(r#"[{"name":"Old","songs":[{"name":"Track","audio":"content://old"}]}]"#).unwrap();let d=&p[0].tracks[0].demos[0];assert_eq!(d.title,"Original demo");assert_eq!(d.audio_reference,"content://old");}
 #[test]fn round_trip_preserves_supported_fields(){let p=import_projects_json(DATA).unwrap();let s=export_projects_json(&p).unwrap();assert_eq!(import_projects_json(&s).unwrap(),p);}
 #[test]fn generated_ids_are_deterministic(){let j=r#"[{"name":"A","songs":[{"name":"B","demos":[{"name":"D","uri":"content://d"}]}]}]"#;let p=import_projects_json(j).unwrap();assert_eq!(p[0].id,"legacy-release-1");assert_eq!(p[0].tracks[0].id,"legacy-release-1-track-1");assert_eq!(p[0].tracks[0].demos[0].id,"legacy-release-1-track-1-demo-1");}
 #[test]fn validation_rejects_blank_and_duplicate_ids(){let mut p=import_projects_json(DATA).unwrap().remove(0);p.id.clear();p.title.clear();p.tracks.push(p.tracks[0].clone());let e=validate_release(&p);assert!(e.contains(&"Release ID must not be blank.".into()));assert!(e.contains(&"Release title must not be blank.".into()));assert!(e.contains(&"Track IDs must be unique.".into()));}
 #[test]fn validation_allows_demo_drafts_without_audio_uri(){let mut p=import_projects_json(DATA).unwrap().remove(0);p.tracks[0].demos[0].audio_reference.clear();assert!(validate_release(&p).is_empty());}
 #[test]fn validation_detects_duplicate_ids_across_library(){let mut projects=import_projects_json(DATA).unwrap();let mut second=projects[0].clone();second.title="Second release".into();projects.push(second);let errors=validate_projects(&projects);assert!(errors.iter().any(|e|e=="Release IDs must be unique."));assert!(errors.iter().any(|e|e=="Track IDs must be unique across releases."));assert!(errors.iter().any(|e|e=="Demo IDs must be unique across the library."));}

 #[test]
 fn lrc_parser_supports_fractional_and_multiple_timestamps() {
  let lines=parse_lrc_lyrics("[00:01.2][02:34]Hello\n[1:03.45]World");
  assert_eq!(lines.len(),3);
  assert_eq!(lines[0],LyricLine{start_ms:Some(1200),text:"Hello".into()});
  assert_eq!(lines[1],LyricLine{start_ms:Some(63450),text:"World".into()});
  assert_eq!(lines[2],LyricLine{start_ms:Some(154000),text:"Hello".into()});
 }
 #[test]
 fn lrc_parser_ignores_invalid_tags_and_sorts_timestamps() {
  let lines=parse_lrc_lyrics("[ar:artist]\n[00:10.00]Later\n[00:02.00]Earlier\nplain text");
  assert_eq!(lines.len(),2);
  assert_eq!(lines[0].text,"Earlier");
  assert_eq!(lines[0].start_ms,Some(2000));
  assert_eq!(lines[1].text,"Later");
  assert_eq!(lines[1].start_ms,Some(10000));
 }
 #[test]
 fn lrc_parser_rejects_empty_or_oversized_fractional_parts() {
  let lines=parse_lrc_lyrics("[00:01.]Invalid\n[00:02:1234]Invalid\n[00:03.5]Valid");
  assert_eq!(lines.len(),1);
  assert_eq!(lines[0].start_ms,Some(3500));
  assert_eq!(lines[0].text,"Valid");
 }
 #[test]
 fn lrc_parser_preserves_unicode_and_empty_lyric_lines() {
  let lines=parse_lrc_lyrics("[00:00.00]สวัสดี\n[00:01.00]");
  assert_eq!(lines.len(),2);
  assert_eq!(lines[0].text,"สวัสดี");
  assert_eq!(lines[1].text,"");
 }
}


#[cfg(test)]
mod project_file_storage_tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temporary_project_path() -> std::path::PathBuf {
        let nonce = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("creatz-next-projects-{}-{nonce}/library.json", std::process::id()))
    }

    #[test]
    fn project_file_round_trip_normalizes_legacy_ids() {
        let path = temporary_project_path();
        let legacy = r#"[{"name":"Night Drive","songs":[{"name":"Midnight","audio":"content://demo/1"}]}]"#;
        let saved = save_projects_file(&path, legacy).unwrap();
        assert!(saved.contains("legacy-release-1"));
        let loaded = load_projects_file(&path).unwrap().unwrap();
        let projects = import_projects_json(&loaded).unwrap();
        assert_eq!(projects.len(), 1);
        assert_eq!(projects[0].tracks[0].demos[0].audio_reference, "content://demo/1");
        let _ = fs::remove_dir_all(path.parent().unwrap());
    }

    #[test]
    fn malformed_save_does_not_replace_existing_file() {
        let path = temporary_project_path();
        let valid = r#"[{"id":"release-1","name":"Night Drive","songs":[]}]"#;
        save_projects_file(&path, valid).unwrap();
        let before = fs::read_to_string(&path).unwrap();
        assert!(save_projects_file(&path, "{not-json").is_err());
        assert_eq!(fs::read_to_string(&path).unwrap(), before);
        let _ = fs::remove_dir_all(path.parent().unwrap());
    }

    #[test]
    fn missing_project_file_is_not_an_empty_success() {
        let path = temporary_project_path();
        assert_eq!(load_projects_file(&path).unwrap(), None);
    }
}
