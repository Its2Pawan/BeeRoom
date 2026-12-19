//! Browser-level state glue: settings + tabs + privacy in one profile.

use crate::privacy::PrivacyPolicy;
use crate::settings::Settings;
use crate::tabs::{omnibox_target, TabManager};

pub struct Profile {
    pub name: String,
    pub settings: Settings,
    pub tabs: TabManager,
    pub privacy: PrivacyPolicy,
}

impl Profile {
    pub fn new(name: &str) -> Self {
        Self {
            name: name.to_string(),
            settings: Settings::default(),
            tabs: TabManager::new(),
            privacy: PrivacyPolicy::default(),
        }
    }

    /// Resolve omnibox text to a navigable URL using profile settings.
    pub fn navigate_target(&self, input: &str) -> String {
        omnibox_target(input, &self.settings.search_template)
    }
}
