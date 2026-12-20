from copy import deepcopy
import json
from pathlib import Path
import unittest

from ha_validation import policy, placement, rolling, plan


class HAValidationTests(unittest.TestCase):
    def setUp(self):
        self.deployment = {'metadata': {'uid':'deploy','namespace':'fixture','generation':1},
            'spec': {'replicas':2, 'strategy': {'rollingUpdate': {'maxSurge':1,'maxUnavailable':0}},
                     'selector': {'matchLabels': {'app':'fixture'}}, 'template': {'spec': {
                         'terminationGracePeriodSeconds':30,
                         'tolerations':[{'key':'node.kubernetes.io/'+k,'effect':'NoExecute','tolerationSeconds':30}
                                        for k in ('not-ready','unreachable')],
                         'affinity': {'nodeAffinity': {'requiredDuringSchedulingIgnoredDuringExecution': {
                             'nodeSelectorTerms':[{'matchExpressions':[{'key':'node-role.kubernetes.io/control-plane','operator':'DoesNotExist'}]}]}}},
                         'topologySpreadConstraints':[{'topologyKey':'kubernetes.io/hostname','maxSkew':1,
                             'whenUnsatisfiable':'DoNotSchedule','nodeTaintsPolicy':'Honor','nodeAffinityPolicy':'Honor',
                             'matchLabelKeys':['pod-template-hash'],
                             'labelSelector': {'matchLabels': {'app':'fixture'}}}],
                         'containers':[dict.fromkeys(('startupProbe','readinessProbe','livenessProbe'),{'fixture':True}) |
                                       {'resources': {'requests':{'cpu':'10m','memory':'16Mi'},'limits':{'cpu':'100m','memory':'32Mi'}}}]}}},
            'status': {'availableReplicas':2,'updatedReplicas':2,'observedGeneration':1}}
        self.nodes=[{'metadata': {'name':n,'labels':{'kubernetes.io/hostname':n}},'status': {'conditions':[{'type':'Ready','status':'True'}]}} for n in ('worker1','worker2')]
        self.pods=[{'metadata': {'uid':n,'namespace':'fixture','labels':{'app':'fixture'}},
                    'spec': {'nodeName':n},'status': {'conditions':[{'type':'Ready','status':'True'}]}} for n in ('worker1','worker2')]

    def test_policy_and_actual_two_worker_placement(self):
        policy(self.deployment)
        self.assertEqual(placement(self.deployment,self.nodes,self.pods),{'worker1':1,'worker2':1})

    def test_all_real_overlays_honor_taints_without_requiring_two_eligible_domains(self):
        root=Path(__file__).resolve().parents[2]
        paths=list((root/'deploy/overlays/ha').glob('*-service.json'))+[root/'deploy/overlays/ha/api-gateway.json',root/'deploy/overlays/ha/frontend.json',root/'deploy/overlays/ml-ha/deployment.json']
        self.assertEqual(len(paths),9)
        for path in paths:
            for spread in json.loads(path.read_text())['spec']['template']['spec']['topologySpreadConstraints']:
                self.assertEqual(spread['nodeTaintsPolicy'],'Honor')
                self.assertEqual(spread['nodeAffinityPolicy'],'Honor')
                self.assertEqual(spread['minDomains'],1)
                self.assertEqual(spread['matchLabelKeys'],['pod-template-hash'])
                self.assertEqual(spread['whenUnsatisfiable'],'DoNotSchedule')

    def test_default_ignore_or_wildcard_toleration_is_not_safe(self):
        broken=deepcopy(self.deployment)
        del broken['spec']['template']['spec']['topologySpreadConstraints'][0]['nodeTaintsPolicy']
        with self.assertRaises(ValueError): policy(broken)
        broken=deepcopy(self.deployment)
        broken['spec']['template']['spec']['tolerations'].append({'operator':'Exists','effect':''})
        with self.assertRaises(ValueError): policy(broken)

    def test_single_node_or_concentrated_replicas_is_not_worker_ha(self):
        with self.assertRaises(ValueError): placement(self.deployment,self.nodes[:1],self.pods)
        self.pods[1]['spec']['nodeName']='worker1'
        with self.assertRaises(ValueError): placement(self.deployment,self.nodes,self.pods)

    def test_zero_or_undersized_limits_are_not_a_resource_budget(self):
        for limit in ('0','5m'):
            broken=deepcopy(self.deployment)
            broken['spec']['template']['spec']['containers'][0]['resources']['limits']['cpu']=limit
            with self.assertRaises(ValueError): policy(broken)

    def samples(self):
        rows=[{'elapsed_seconds':i,'deployment':deepcopy(self.deployment),'http_status':200,
               'http_up':True,'ready_pod_uids':['old1','old2']} for i in range(3)]
        rows[-1]['deployment']['metadata']['generation']=2
        rows[-1]['deployment']['status']['observedGeneration']=2
        rows[-1]['ready_pod_uids']=['new1','new2']
        return rows

    def test_real_replacement_without_lost_availability(self):
        rolling(self.samples())
        self.assertFalse(plan()['execute'])

    def test_http_outage_missing_window_or_no_replacement_is_rejected(self):
        for mutation in ('outage','gap','unchanged','unready'):
            rows=self.samples()
            if mutation=='outage': rows[1]['http_status']=503
            elif mutation=='gap': rows[1]['elapsed_seconds']=5
            elif mutation=='unchanged': rows[-1]['ready_pod_uids']=['old1','old2']
            else: rows[1]['deployment']['status']['availableReplicas']=1
            with self.assertRaises(ValueError): rolling(rows)
