import { SdkWorld } from '../support/world';
import { Given, When } from '@cucumber/cucumber';
import { FeatureStateUpdate } from '../apis/edge';
import { expect } from 'chai';
import waitForExpect from "wait-for-expect";

Given(/^I use the Test SDK to update feature (.*) to (locked|unlocked) and (on|off)$/, async function(key: string,
                          locked: string, onoff: string) {
  const world = this as SdkWorld;

  await waitForExpect(async () => {
    const response = await world.edgeApi.setFeatureState(world.serviceAccountPermission.sdkUrlClientEval.replace("/", "+"),
      key, new FeatureStateUpdate({lock: locked === 'locked', updateValue: true, value: 'on' == onoff}));
    expect(response.status >= 200 && response.status < 300).to.be.true;
  }, 5000, 400);
});

When(/^I (can|cannot) use the Test SDK to turn feature (.*) (on|off)$/, async function(can: string, key: string,
                                                                                      onoff: string) {
  const world = this as SdkWorld;
  let status: number;

  try {
    status = (await world.edgeApi.setFeatureState(world.serviceAccountPermission.sdkUrlClientEval.replace("/", "+"),
      key, new FeatureStateUpdate({updateValue: true, value: 'on' === onoff}))).status;
  } catch (e) {
    if (!e.response) throw e;
    status = e.response.status;
  }

  if (can === 'can') {
    expect(status >= 200 && status < 300, `status was ${status}`).to.be.true;
  } else {
    expect(status).to.eq(403);
  }
});
